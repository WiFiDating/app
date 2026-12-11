package io.github.wifidating.messlabor

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

/**
 * Messdienst: läuft im Vordergrund, protokolliert Akku, Systemzustand,
 * Wi-Fi-Direct-Peers, BLE-Signale und (auf Wunsch) einen Verbindungs- und Durchsatztest.
 * Alles bleibt lokal in einer JSON-Zeilen-Datei.
 */
@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class MeasureService : Service() {

    companion object {
        const val A_START = "start"
        const val A_STOP = "stop"
        const val A_MARK = "mark"
        const val A_CONNECT = "connect"
        const val A_ARM = "arm"
        val BLE_UUID: UUID = UUID.fromString("0000f00d-0000-1000-8000-00805f9b34fb")
        const val TCP_PORT = 8988

        @Volatile var running = false
        @Volatile var label = ""
        @Volatile var startedAt = 0L
        @Volatile var startBatt = -1
        @Volatile var ticks = 0
        @Volatile var maxGapMs = 0L
        @Volatile var peers = 0
        @Volatile var bleSeen = 0
        @Volatile var status = ""
        @Volatile var lastMark = ""
        @Volatile var peakMa = 0
        @Volatile var peakAt = 0L
        @Volatile var lastMarkAt = 0L
        /** Chat-Last-Test: Anzeige im Status */
        @Volatile var chatInfo = ""
        /** Parameter des laufenden Tests, damit die Oberfläche sie nach erneutem Öffnen anzeigen und sperren kann */
        @Volatile var pInterval = 10
        @Volatile var pP2p = true
        @Volatile var pBle = true
        @Volatile var pBleFast = false
        @Volatile var pWake = false
        /** Live-Verlauf für die Kurve: Sekunden seit Start, Akku %, Strom mA */
        val hist = java.util.concurrent.CopyOnWriteArrayList<FloatArray>()
    }

    private val h = Handler(Looper.getMainLooper())
    private var intervalMs = 10_000L
    private var useP2p = true
    private var useBle = true
    private var bleMode = ScanSettings.SCAN_MODE_LOW_POWER
    private var wl: PowerManager.WakeLock? = null

    private var p2p: WifiP2pManager? = null
    private var ch: WifiP2pManager.Channel? = null
    private var lastDiscMs = 0L
    private var lastUp = 0L
    private var lastSelf = ""
    private var lastPeerList: List<WifiP2pDevice> = emptyList()

    private var connectT0 = 0L
    @Volatile private var tcpBusy = false

    /** Einstellung des Chat-Last-Tests (wird mit "Bereit sein" oder "Verbinden" gesetzt) */
    @Volatile private var chatOn = false
    @Volatile private var chatEveryMs = 10_000
    @Volatile private var chatBytes = 200
    @Volatile private var chatSec = 600
    @Volatile private var chatGo = false
    @Volatile private var chatAbort = false

    private fun readChatCfg(i: Intent) {
        chatOn = i.getBooleanExtra("chat", false)
        chatEveryMs = i.getIntExtra("chatEvery", 10).coerceIn(0, 600) * 1000
        chatBytes = i.getIntExtra("chatBytes", 200).coerceIn(16, 100_000)
        chatSec = i.getIntExtra("chatMin", 10).coerceIn(1, 120) * 60
        chatGo = i.getBooleanExtra("chatGo", false)
    }

    private var netCb: ConnectivityManager.NetworkCallback? = null

    /** Protokolliert Netzwechsel (WLAN/Mobil, geprüft, Anmeldeseite, Signal). Keine Namen, keine Adressen. */
    private fun startNetLog() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
                Logger.log("net") {
                    put("wifi", c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                    put("cell", c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                    put("validated", c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                    put("captive", c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
                    put("internet", c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                    if (Build.VERSION.SDK_INT >= 29) put("signal", c.signalStrength)
                    put("down_kbps", c.linkDownstreamBandwidthKbps)
                }
            }
            override fun onLost(n: Network) { Logger.log("net_lost") }
        }
        try { cm.registerDefaultNetworkCallback(cb); netCb = cb } catch (e: Exception) { Logger.log("net_err") { put("msg", e.toString()) } }
    }

    private fun stopNetLog() {
        val cb = netCb ?: return
        try { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } catch (e: Exception) { }
        netCb = null
    }

    private val bleAcc = HashMap<String, MutableList<Int>>()
    @Volatile private var bleStarted = false
    private var bleErrLogged = false
    private var advCb: AdvertiseCallback? = null
    private var scanCb: ScanCallback? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            doTick()
            h.postDelayed(this, intervalMs)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Logger.init(this)
        when (intent?.action) {
            A_START -> start(intent)
            A_STOP -> stopAll()
            A_MARK -> {
                val l = intent.getStringExtra("label") ?: ""
                Logger.log("mark") { put("label", l) }
                lastMark = l; lastMarkAt = System.currentTimeMillis()
            }
            A_ARM -> { readChatCfg(intent); chatInfo = "Chat-Last bereit (${chatEveryMs / 1000}s, ${chatBytes}B, ${chatSec / 60}min), anderes Handy verbindet"; Logger.log("chat_arm") { put("every_ms", chatEveryMs); put("bytes", chatBytes); put("sec", chatSec) } }
            A_CONNECT -> { readChatCfg(intent); connectFirstPeer() }
            else -> if (!running) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("mess", "Messung", NotificationManager.IMPORTANCE_LOW))
        val pi = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "mess")
            .setContentTitle("WiFiDating Messlabor")
            .setContentText("Messung läuft: $label")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun start(i: Intent) {
        if (running) return
        label = i.getStringExtra("label") ?: "test"
        intervalMs = (i.getIntExtra("interval", 10).coerceIn(2, 600)) * 1000L
        useP2p = i.getBooleanExtra("p2p", true)
        useBle = i.getBooleanExtra("ble", true)
        val ble = i.getStringExtra("bleMode") ?: "low"
        bleMode = when (ble) {
            "high" -> ScanSettings.SCAN_MODE_LOW_LATENCY
            "mid" -> ScanSettings.SCAN_MODE_BALANCED
            else -> ScanSettings.SCAN_MODE_LOW_POWER
        }
        val useWl = i.getBooleanExtra("wakelock", false)
        pInterval = (intervalMs / 1000).toInt(); pP2p = useP2p; pBle = useBle; pBleFast = ble == "high"; pWake = useWl

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(1, notification())
        }
        running = true
        startedAt = System.currentTimeMillis()
        ticks = 0; maxGapMs = 0; peers = 0; bleSeen = 0; hist.clear(); lastMark = ""; lastMarkAt = 0L; chatInfo = ""; peakMa = 0; peakAt = 0L; bleStarted = false
        startBatt = battLevel()
        lastUp = SystemClock.elapsedRealtime()
        lastSelf = ""
        status = "läuft"

        if (useWl) {
            val pm = getSystemService(PowerManager::class.java)
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "messlabor:wl").also { it.acquire() }
        }

        Logger.log("start") {
            put("label", label)
            put("model", Build.MANUFACTURER + " " + Build.MODEL)
            put("sdk", Build.VERSION.SDK_INT)
            put("release", Build.VERSION.RELEASE)
            put("interval_s", intervalMs / 1000)
            put("p2p", useP2p)
            put("ble", useBle)
            put("bleMode", ble)
            put("wakelock", useWl)
            put("batt", startBatt)
        }

        if (useP2p) initP2p()
        if (useBle) startBle()
        startNetLog()
        h.post(tick)
    }

    // ---------------------------------------------------------------- Messung pro Takt

    private fun battLevel(): Int {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1
        val l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val s = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (l < 0) -1 else (l * 100 / s)
    }

    private fun doTick() {
        val now = SystemClock.elapsedRealtime()
        val gap = now - lastUp
        lastUp = now
        ticks++
        if (ticks > 1 && gap > maxGapMs) maxGapMs = gap

        val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = getSystemService(BatteryManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val bt = getSystemService(BluetoothManager::class.java)?.adapter

        Logger.log("tick") {
            put("gap_ms", gap)
            put("batt", battLevel())
            put("temp_dc", bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1)
            put("charging", (bi?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
            put("cur_ua", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
            put("cnt_uah", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER))
            put("screen", pm.isInteractive)
            put("doze", pm.isDeviceIdleMode)
            put("psave", pm.isPowerSaveMode)
            put("ignoreOpt", pm.isIgnoringBatteryOptimizations(packageName))
            if (Build.VERSION.SDK_INT >= 28) {
                put("bucket", getSystemService(UsageStatsManager::class.java).appStandbyBucket)
                put("locOn", getSystemService(LocationManager::class.java).isLocationEnabled)
            }
            put("wifiOn", wm.isWifiEnabled)
            put("wifiRssi", if (wm.isWifiEnabled) wm.connectionInfo?.rssi ?: 0 else 0)
            put("btOn", bt?.isEnabled ?: false)
        }

        // BLE-Sammlung dieses Takts
        if (useBle) {
            val arr = JSONArray()
            synchronized(bleAcc) {
                for ((a, l) in bleAcc) {
                    val o = JSONObject()
                    o.put("a", a); o.put("n", l.size); o.put("rssi", l.average().toInt())
                    arr.put(o)
                }
                bleSeen = bleAcc.size
                bleAcc.clear()
            }
            Logger.log("ble") { put("n", arr.length()); put("peers", arr) }
        }

        if (useP2p) {
            val p = p2p; val c = ch
            if (p != null && c != null) {
                if (now - lastDiscMs > 90_000) discover()
                p.requestPeers(c) { list ->
                    val devs = list.deviceList.toList()
                    lastPeerList = devs
                    peers = devs.size
                    Logger.log("p2p") {
                        put("n", devs.size)
                        put("devs", devArray(devs))
                    }
                }
            }
        }
        hist.add(floatArrayOf((System.currentTimeMillis() - startedAt) / 1000f, battLevel().toFloat(), Math.abs(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)) / 1000f))
        if (hist.size > 2000) hist.removeAt(0)
        val curMa = (Math.abs(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)) / 1000)
        if (curMa > peakMa && curMa < 100000) { peakMa = curMa; peakAt = System.currentTimeMillis() }
        if (useBle && !bleStarted) startBle()
        status = "Takt $ticks · Akku ${battLevel()}% · Peers $peers · BLE $bleSeen"
    }

    private fun devArray(devs: List<WifiP2pDevice>): JSONArray {
        val a = JSONArray()
        for (d in devs) {
            val o = JSONObject()
            o.put("name", d.deviceName); o.put("addr", d.deviceAddress)
            o.put("st", d.status); o.put("type", d.primaryDeviceType ?: "")
            a.put(o)
        }
        return a
    }

    // ---------------------------------------------------------------- Wi-Fi Direct

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val p = p2p ?: return
            val chn = ch ?: return
            when (i.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val on = i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1) == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    Logger.log("p2p_state") { put("enabled", on) }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    p.requestPeers(chn) { list ->
                        lastPeerList = list.deviceList.toList()
                        peers = lastPeerList.size
                        Logger.log("p2p_chg") { put("n", lastPeerList.size) }
                    }
                }
                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                    val d = i.getParcelableExtra<WifiP2pDevice>(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                    if (d != null) {
                        val key = d.deviceName + "|" + d.deviceAddress
                        if (key != lastSelf) {
                            lastSelf = key
                            Logger.log("p2p_self") { put("name", d.deviceName); put("addr", d.deviceAddress); put("st", d.status) }
                        }
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    p.requestConnectionInfo(chn) { info ->
                        if (info != null && info.groupFormed) onGroup(info)
                    }
                }
            }
        }
    }

    private fun initP2p() {
        val p = getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        if (p == null) { Logger.log("p2p_err") { put("msg", "kein Wi-Fi Direct auf diesem Gerät") }; return }
        p2p = p
        ch = p.initialize(this, Looper.getMainLooper(), null)
        val f = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(this, rx, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        discover()
    }

    private fun discover() {
        val p = p2p ?: return
        val c = ch ?: return
        lastDiscMs = SystemClock.elapsedRealtime()
        try {
            p.discoverPeers(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { Logger.log("p2p_disc") { put("ok", true) } }
                override fun onFailure(code: Int) { Logger.log("p2p_disc") { put("ok", false); put("code", code) } }
            })
        } catch (e: SecurityException) {
            Logger.log("p2p_err") { put("msg", "Berechtigung fehlt: " + e.message) }
        }
    }

    private fun connectFirstPeer() {
        val p = p2p; val c = ch
        if (p == null || c == null) { Logger.log("p2p_err") { put("msg", "Verbinden: Wi-Fi Direct nicht aktiv") }; return }
        val d = lastPeerList.firstOrNull { it.status == WifiP2pDevice.AVAILABLE } ?: lastPeerList.firstOrNull()
        if (d == null) { Logger.log("p2p_err") { put("msg", "Verbinden: kein Peer gefunden") }; return }
        val cfg = WifiP2pConfig().apply {
            deviceAddress = d.deviceAddress
            wps.setup = WpsInfo.PBC
            if (chatOn) groupOwnerIntent = if (chatGo) 15 else 0
        }
        connectT0 = SystemClock.elapsedRealtime()
        Logger.log("p2p_connect_try") { put("peer", d.deviceName); put("addr", d.deviceAddress); put("chat", chatOn); put("go_intent", if (!chatOn) -1 else if (chatGo) 15 else 0) }
        status = "verbinde mit ${d.deviceName} …"
        p.connect(c, cfg, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { Logger.log("p2p_connect_req") { put("ok", true) } }
            override fun onFailure(code: Int) { Logger.log("p2p_connect_req") { put("ok", false); put("code", code) } }
        })
    }

    private fun onGroup(info: WifiP2pInfo) {
        if (tcpBusy) return
        val ms = if (connectT0 > 0) SystemClock.elapsedRealtime() - connectT0 else -1L
        Logger.log("p2p_group") {
            put("connect_ms", ms)
            put("owner", info.isGroupOwner)
            put("go", info.groupOwnerAddress?.hostAddress ?: "")
        }
        connectT0 = 0
        runTcp(info)
    }

    /** Kleiner Test: 10 Ping-Pongs (Latenz) und 1 MB senden (Durchsatz). Der Gruppenbesitzer ist Server. */
    private fun runTcp(info: WifiP2pInfo) {
        tcpBusy = true
        Thread {
            try {
                if (info.isGroupOwner) {
                    ServerSocket(TCP_PORT).use { ss ->
                        ss.soTimeout = 60_000
                        ss.accept().use { s ->
                            val inp = DataInputStream(s.getInputStream())
                            val out = s.getOutputStream()
                            val mode = inp.read()
                            if (mode == 'C'.code) { serveChat(s, inp, out); return@use }
                            repeat(10) { out.write(inp.read()); out.flush() }
                            val n = inp.readInt()
                            val buf = ByteArray(8192)
                            var got = 0
                            while (got < n) {
                                val r = inp.read(buf, 0, minOf(buf.size, n - got))
                                if (r < 0) break
                                got += r
                            }
                            out.write(1); out.flush()
                            Logger.log("tcp_server") { put("bytes", got) }
                        }
                    }
                } else {
                    val host = info.groupOwnerAddress.hostAddress
                    var sock: Socket? = null
                    var tries = 0
                    while (sock == null && tries < 20) {
                        tries++
                        try {
                            val s = Socket()
                            s.connect(InetSocketAddress(host, TCP_PORT), 2000)
                            sock = s
                        } catch (e: Exception) {
                            Thread.sleep(1000)
                        }
                    }
                    if (sock == null) throw IllegalStateException("keine TCP-Verbindung nach $tries Versuchen")
                    sock.use { s ->
                        val inp = DataInputStream(s.getInputStream())
                        val out = DataOutputStream(s.getOutputStream())
                        if (chatOn) { out.write('C'.code); runChatClient(s, inp, out); return@use }
                        out.write('T'.code)
                        val rtts = ArrayList<Double>()
                        repeat(10) {
                            val t = System.nanoTime()
                            out.write(1); out.flush(); inp.read()
                            rtts.add((System.nanoTime() - t) / 1e6)
                        }
                        val n = 1_000_000
                        val chunk = ByteArray(8192) { (it * 31).toByte() }
                        val t0 = System.nanoTime()
                        out.writeInt(n)
                        var sent = 0
                        while (sent < n) {
                            val k = minOf(chunk.size, n - sent)
                            out.write(chunk, 0, k); sent += k
                        }
                        out.flush(); inp.read()
                        val sec = (System.nanoTime() - t0) / 1e9
                        Logger.log("tcp") {
                            put("tries", tries)
                            put("rtt_avg_ms", rtts.average())
                            put("rtt_max_ms", rtts.max())
                            put("bytes", n)
                            put("kb_s", (n / 1024.0) / sec)
                        }
                        status = "TCP-Test: %.0f KB/s, Ping ø %.0f ms".format((n / 1024.0) / sec, rtts.average())
                    }
                }
            } catch (e: Exception) {
                Logger.log("tcp_err") { put("msg", e.toString()) }
            } finally {
                tcpBusy = false
                h.post { leaveGroup() }
            }
        }.start()
    }

    /** Chat-Last, Client: schickt in festem Takt kleine Nachrichten, der Server schickt sie zurück (Last in beide Richtungen). */
    private fun runChatClient(s: Socket, inp: DataInputStream, out: DataOutputStream) {
        val every = chatEveryMs; val size = chatBytes; val total = chatSec
        chatAbort = false
        out.writeInt(every); out.writeInt(size); out.writeInt(total); out.flush()
        s.soTimeout = maxOf(30_000, every * 3)
        Logger.log("chat_start") { put("role", "client"); put("every_ms", every); put("bytes", size); put("sec", total) }
        val payload = ByteArray(size) { (it * 7).toByte() }
        val echo = ByteArray(size)
        val t0 = SystemClock.elapsedRealtime()
        var msgs = 0; var fails = 0; var sumRtt = 0.0; var maxRtt = 0.0; var winStart = t0; var winMsgs = 0
        var next = t0
        try {
            while (running && !chatAbort && SystemClock.elapsedRealtime() - t0 < total * 1000L) {
                val t = System.nanoTime()
                out.writeInt(size); out.write(payload); out.flush()
                inp.readFully(echo)
                val rtt = (System.nanoTime() - t) / 1e6
                msgs++; winMsgs++; sumRtt += rtt; if (rtt > maxRtt) maxRtt = rtt
                val now = SystemClock.elapsedRealtime()
                if (now - winStart >= 60_000) {
                    val m = winMsgs; val a = sumRtt / maxOf(1, msgs)
                    Logger.log("chat") { put("msgs_total", msgs); put("msgs_min", m); put("rtt_avg_ms", a); put("rtt_max_ms", maxRtt) }
                    winStart = now; winMsgs = 0
                }
                chatInfo = "Chat-Last: $msgs Nachrichten, Ping ø %.0f ms, noch %d Min".format(sumRtt / msgs, maxOf(0, (total - (now - t0) / 1000) / 60))
                if (every > 0) {
                    next += every
                    val wait = next - SystemClock.elapsedRealtime()
                    if (wait > 0) Thread.sleep(wait) else next = SystemClock.elapsedRealtime()
                }
            }
            out.writeInt(0); out.flush()
        } catch (e: Exception) {
            fails++
            Logger.log("chat_err") { put("msg", e.toString()); put("msgs", msgs) }
        }
        Logger.log("chat_end") {
            put("role", "client"); put("msgs", msgs); put("fails", fails)
            put("rtt_avg_ms", if (msgs > 0) sumRtt / msgs else 0.0); put("rtt_max_ms", maxRtt)
            put("dur_s", (SystemClock.elapsedRealtime() - t0) / 1000)
        }
        chatInfo = "Chat-Last fertig: $msgs Nachrichten, $fails Fehler"
    }

    /** Chat-Last, Server (Fadenhalter oder Gegenstelle): liest Nachrichten und schickt sie zurück. */
    private fun serveChat(s: Socket, inp: DataInputStream, out: java.io.OutputStream) {
        val every = inp.readInt(); val size = inp.readInt(); val total = inp.readInt()
        s.soTimeout = maxOf(30_000, every * 3)
        Logger.log("chat_start") { put("role", "server"); put("every_ms", every); put("bytes", size); put("sec", total) }
        val t0 = SystemClock.elapsedRealtime()
        var msgs = 0
        try {
            while (running) {
                val n = inp.readInt()
                if (n <= 0 || n > 200_000) break
                val b = ByteArray(n); inp.readFully(b)
                out.write(b); out.flush()
                msgs++
                chatInfo = "Chat-Last (Gegenstelle): $msgs Nachrichten"
            }
        } catch (e: Exception) {
            Logger.log("chat_err") { put("msg", e.toString()); put("msgs", msgs) }
        }
        Logger.log("chat_end") { put("role", "server"); put("msgs", msgs); put("dur_s", (SystemClock.elapsedRealtime() - t0) / 1000) }
        chatInfo = "Chat-Last fertig: $msgs Nachrichten"
    }

    private fun leaveGroup() {
        val p = p2p ?: return
        val c = ch ?: return
        try {
            p.removeGroup(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { Logger.log("p2p_group_removed") { put("ok", true) } }
                override fun onFailure(code: Int) { Logger.log("p2p_group_removed") { put("ok", false); put("code", code) } }
            })
        } catch (e: SecurityException) { /* ignorieren */ }
    }

    // ---------------------------------------------------------------- BLE

    private fun startBle() {
        val bt = getSystemService(BluetoothManager::class.java)?.adapter
        if (bt == null || !bt.isEnabled) {
            if (!bleErrLogged) { bleErrLogged = true; Logger.log("ble_err") { put("msg", "Bluetooth aus oder nicht vorhanden (neuer Versuch bei jedem Takt)") } }
            return
        }
        if (bleErrLogged) { bleErrLogged = false; Logger.log("ble_late_start") { put("msg", "Bluetooth jetzt an, BLE gestartet") } }
        bleStarted = true
        try {
            val adv = bt.bluetoothLeAdvertiser
            if (adv != null) {
                val cb = object : AdvertiseCallback() {
                    override fun onStartSuccess(s: AdvertiseSettings?) { Logger.log("ble_adv") { put("ok", true) } }
                    override fun onStartFailure(code: Int) { Logger.log("ble_adv") { put("ok", false); put("code", code) } }
                }
                advCb = cb
                adv.startAdvertising(
                    AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                        .setConnectable(false).build(),
                    AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(BLE_UUID)).build(),
                    cb
                )
            }
            val sc = bt.bluetoothLeScanner
            if (sc != null) {
                val cb = object : ScanCallback() {
                    override fun onScanResult(type: Int, r: ScanResult) {
                        synchronized(bleAcc) { bleAcc.getOrPut(r.device.address) { ArrayList() }.add(r.rssi) }
                    }
                    override fun onScanFailed(code: Int) { Logger.log("ble_scan") { put("ok", false); put("code", code) } }
                }
                scanCb = cb
                sc.startScan(
                    listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(BLE_UUID)).build()),
                    ScanSettings.Builder().setScanMode(bleMode).build(),
                    cb
                )
            }
        } catch (e: SecurityException) {
            Logger.log("ble_err") { put("msg", "Berechtigung fehlt: " + e.message) }
        }
    }

    private fun stopBle() {
        val bt = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        try {
            advCb?.let { bt.bluetoothLeAdvertiser?.stopAdvertising(it) }
            scanCb?.let { bt.bluetoothLeScanner?.stopScan(it) }
        } catch (e: Exception) { /* ignorieren */ }
        advCb = null; scanCb = null
    }

    // ---------------------------------------------------------------- Ende

    private fun stopAll() {
        if (running) {
            running = false
            chatAbort = true
            h.removeCallbacks(tick)
            val dur = (System.currentTimeMillis() - startedAt) / 1000
            val end = battLevel()
            Logger.log("stop") {
                put("label", label)
                put("dur_s", dur)
                put("batt_start", startBatt)
                put("batt_end", end)
                put("ticks", ticks)
                put("max_gap_s", maxGapMs / 1000)
            }
            try { p2p?.stopPeerDiscovery(ch, null) } catch (e: Exception) { }
            try { unregisterReceiver(rx) } catch (e: Exception) { }
            leaveGroup()
            stopBle()
            stopNetLog()
            wl?.let { if (it.isHeld) it.release() }
            wl = null
            p2p = null; ch = null
            status = "gestoppt"
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (running) stopAll()
        super.onDestroy()
    }
}
