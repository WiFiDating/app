package io.github.wifidating.messlabor

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/** Einfache Oberfläche ohne Zusatzbibliotheken: Messung starten, markieren, verbinden, exportieren. */
class MainActivity : Activity() {

    private lateinit var tvStatus: TextView
    private lateinit var etLabel: EditText
    private lateinit var etInterval: EditText
    private lateinit var etMark: EditText
    private lateinit var cbP2p: CheckBox
    private lateinit var cbBle: CheckBox
    private lateinit var cbWake: CheckBox
    private lateinit var cbBleFast: CheckBox
    private lateinit var etChatEvery: EditText
    private lateinit var etChatBytes: EditText
    private lateinit var etChatMin: EditText
    private lateinit var cbChatGo: CheckBox
    private val ui = Handler(Looper.getMainLooper())

    private val refresh = object : Runnable {
        override fun run() {
            tvStatus.text = statusText(); chart.invalidate(); syncLock()
            ui.postDelayed(this, 1000)
        }
    }

    private lateinit var chart: LiveChart
    private lateinit var btnStart: Button
    private var locked: Boolean? = null
    private val prefs by lazy { getSharedPreferences("letzter_test", MODE_PRIVATE) }

    /** Eingaben sperren, solange ein Test läuft. Beim Sperren die Werte des laufenden Tests anzeigen. */
    private fun syncLock() {
        val run = MeasureService.running
        if (run) {
            etLabel.setText(MeasureService.label); etInterval.setText(MeasureService.pInterval.toString())
            cbP2p.isChecked = MeasureService.pP2p; cbBle.isChecked = MeasureService.pBle
            cbBleFast.isChecked = MeasureService.pBleFast; cbWake.isChecked = MeasureService.pWake
        }
        if (locked == run) return
        locked = run
        for (v in listOf<View>(etLabel, etInterval, cbP2p, cbBle, cbBleFast, cbWake, btnStart)) { v.isEnabled = !run; v.alpha = if (run) 0.4f else 1f }
    }

    private fun saveParams() {
        prefs.edit().putString("label", etLabel.text.toString()).putString("interval", etInterval.text.toString())
            .putBoolean("p2p", cbP2p.isChecked).putBoolean("ble", cbBle.isChecked)
            .putBoolean("fast", cbBleFast.isChecked).putBoolean("wake", cbWake.isChecked).apply()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Logger.init(this)
        window.statusBarColor = Ui.BG; window.navigationBarColor = Ui.BG
        val pad = Ui.dp(this, 16)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad); setBackgroundColor(Ui.BG) }
        fun text(t: String, size: Float = 16f, bold: Boolean = false, color: Int = Ui.SOFT) = Ui.text(this, t, size, color, bold)
        fun btn(t: String, primary: Boolean = false, f: () -> Unit) = Ui.button(this, t, primary, f)
        fun card(vararg v: View) = Ui.card(this).also { c -> v.forEach { c.addView(it) } }
        fun head(t: String) = text(t, 18f, true, Ui.TXT)

        tvStatus = text("", 15f)
        chart = LiveChart(this)
        etLabel = Ui.edit(this, "Name des Tests (z. B. cafe-bildschirm-aus)", "test1")
        etInterval = Ui.edit(this, "Takt in Sekunden", "10", true)
        etMark = Ui.edit(this, "Marker (z. B. 5 m, Wand dazwischen)", "")
        cbP2p = Ui.check(this, "Wi-Fi Direct Suche", true)
        cbBle = Ui.check(this, "Bluetooth LE senden und suchen", true)
        cbBleFast = Ui.check(this, "BLE schnell scannen (mehr Akku)", false)
        cbWake = Ui.check(this, "Wakelock halten (Vergleichsmessung, mehr Akku)", false)

        root.addView(text("WiFiDating Messlabor", 26f, true, Ui.TXT))
        root.addView(text("Misst Akku, Wi-Fi Direct, BLE und Hintergrundbetrieb. Alles bleibt lokal auf diesem Handy. Fremde Geräte werden nur als anonyme Kennung ohne Namen gespeichert. Die App sendet nichts ins Internet, Daten verlassen das Handy nur, wenn du sie selbst exportierst.", 14f, false, Ui.SUB).apply { setPadding(0, 0, 0, Ui.dp(this@MainActivity, 12)) })

        root.addView(card(head("Status"), tvStatus, chart))
        root.addView(card(head("Test"), etLabel, etInterval, cbP2p, cbBle, cbBleFast, cbWake,
            Ui.button(this, "Messung starten", true) { startMeasure() }.also { btnStart = it }, btn("Messung stoppen") { send(MeasureService.A_STOP) }))
        root.addView(card(head("Marker und Verbindung"), etMark, btn("Marker setzen") {
            send(MeasureService.A_MARK) { putExtra("label", etMark.text.toString()) }; toast("Marker gesetzt")
        }, text("Verbinden öffnet Wi-Fi Direct zum ersten gefundenen Handy. Das andere Handy bestätigt. Danach: 10 Pings und 1 MB.", 14f, false, Ui.SUB).apply { setPadding(0, Ui.dp(this@MainActivity, 8), 0, 0) },
            btn("Mit erstem Peer verbinden und testen") { send(MeasureService.A_CONNECT) }))
        etChatEvery = Ui.edit(this, "Takt in Sekunden (0 = Dauerstrom)", prefs.getString("cEvery", "10") ?: "10", true)
        etChatBytes = Ui.edit(this, "Größe pro Nachricht in Byte (Chat ≈ 200)", prefs.getString("cBytes", "200") ?: "200", true)
        etChatMin = Ui.edit(this, "Dauer in Minuten", prefs.getString("cMin", "10") ?: "10", true)
        cbChatGo = Ui.check(this, "Ich will Fadenhalter sein (Group Owner)", prefs.getBoolean("cGo", false))
        fun chatExtra(i: Intent) {
            prefs.edit().putString("cEvery", etChatEvery.text.toString()).putString("cBytes", etChatBytes.text.toString())
                .putString("cMin", etChatMin.text.toString()).putBoolean("cGo", cbChatGo.isChecked).apply()
            i.putExtra("chat", true)
            i.putExtra("chatEvery", etChatEvery.text.toString().toIntOrNull() ?: 10)
            i.putExtra("chatBytes", etChatBytes.text.toString().toIntOrNull() ?: 200)
            i.putExtra("chatMin", etChatMin.text.toString().toIntOrNull() ?: 10)
            i.putExtra("chatGo", cbChatGo.isChecked)
        }
        root.addView(card(head("Chat-Last (zwei Handys)"),
            text("Misst, was Plaudern per Wi-Fi Direct extra kostet. Auf beiden Handys die Messung starten, dann auf einem „Bereit sein“, auf dem anderen „Verbinden“ (das erste bestätigt). Takt und Größe sendet das Handy, das nicht Fadenhalter ist. Tipp: Marker setzen, wann du Ruhe, Chat oder Dauerstrom testest.", 14f, false, Ui.SUB).apply { setPadding(0, 0, 0, Ui.dp(this@MainActivity, 8)) },
            etChatEvery, etChatBytes, etChatMin, cbChatGo,
            btn("Bereit sein (anderes Handy verbindet)") {
                if (!MeasureService.running) toast("Erst die Messung starten") else send(MeasureService.A_ARM) { chatExtra(this) }
            },
            btn("Verbinden und Chat-Last starten") {
                if (!MeasureService.running) toast("Erst die Messung starten") else send(MeasureService.A_CONNECT) { chatExtra(this) }
            }))
        root.addView(card(head("System"),
            btn("Akku-Optimierung öffnen") { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
            btn("App-Info (Akku, Berechtigungen)") { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }))
        root.addView(card(head("Messdaten"),
            btn("Exportieren (Teilen)", true) { export() },
            btn("Löschen") { if (MeasureService.running) toast("Erst die Messung stoppen") else { Logger.clear(); toast("Gelöscht") } }))

        if (!MeasureService.running) {
            prefs.getString("label", null)?.let { etLabel.setText(it) }
            prefs.getString("interval", null)?.let { etInterval.setText(it) }
            cbP2p.isChecked = prefs.getBoolean("p2p", true); cbBle.isChecked = prefs.getBoolean("ble", true)
            cbBleFast.isChecked = prefs.getBoolean("fast", false); cbWake.isChecked = prefs.getBoolean("wake", false)
        }
        syncLock()
        if (!prefs.getBoolean("einwilligung_v1", false)) showConsent()
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(root, ViewGroup.LayoutParams(-1, -2)) })
    }

    /** Einwilligung beim ersten Start: sagt klar, was gespeichert wird und was nicht. Ohne Zustimmung schließt sich die App. */
    private fun showConsent() {
        val t = "Was die App speichert (nur auf diesem Handy):\n" +
            "• Akkustand, Strom, Temperatur, Bildschirm an oder aus, Energiesparmodus\n" +
            "• Wi-Fi-Direct- und Bluetooth-Geräte in der Nähe, nur als anonyme Kennung und Gerätetyp, ohne Namen\n" +
            "• Wie stabil das WLAN und das Netz sind (kein Name, keine Adresse)\n" +
            "• Testname und Marker, die du selbst eintippst\n\n" +
            "Was die App nicht tut:\n" +
            "• Keinen Standort und kein GPS speichern\n" +
            "• Keine Chats, Kontakte oder Nachrichten lesen\n" +
            "• Nichts ins Internet senden. Die Datei verlässt dein Handy nur, wenn du sie selbst teilst.\n\n" +
            "Hinweis Android 12 und älter: Android verlangt für Wi-Fi Direct die Standort-Berechtigung und einen eingeschalteten Ortungsdienst. Die App nutzt keinen Standort und speichert keinen.\n\n" +
            "Fremde Geräte werden immer anonymisiert. Dafür gibt es keinen Schalter."
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Bevor du misst")
            .setMessage(t)
            .setCancelable(false)
            .setPositiveButton("Einverstanden") { _, _ -> prefs.edit().putBoolean("einwilligung_v1", true).apply() }
            .setNegativeButton("Nein, schließen") { _, _ -> finish() }
            .show()
    }

    override fun onResume() { super.onResume(); ui.post(refresh) }
    override fun onPause() { super.onPause(); ui.removeCallbacks(refresh) }

    private fun statusText(): String {
        val pm = getSystemService(PowerManager::class.java)
        val sb = StringBuilder()
        sb.append(if (MeasureService.running) "● Messung läuft: ${MeasureService.label}\n" else "○ keine Messung\n")
        if (MeasureService.running) {
            val min = (System.currentTimeMillis() - MeasureService.startedAt) / 60000
            sb.append("Dauer $min Min · Akku ${MeasureService.startBatt}% → jetzt\n")
            sb.append(MeasureService.status).append("\n")
            if (MeasureService.chatInfo.isNotEmpty()) sb.append(MeasureService.chatInfo).append("\n")
            if (MeasureService.peakAt > 0) {
                val t = java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(MeasureService.peakAt))
                sb.append("Stromspitze: ${MeasureService.peakMa} mA um $t\n")
            }
            if (MeasureService.lastMarkAt > 0) {
                val ago = (System.currentTimeMillis() - MeasureService.lastMarkAt) / 60000
                sb.append("Letzter Marker: ").append(MeasureService.lastMark.ifBlank { "(ohne Text)" }).append(if (ago < 1) " (gerade eben)\n" else " (vor $ago Min)\n")
            }
        }
        sb.append("Protokoll: ${Logger.count} Einträge\n")
        sb.append("Akku-Optimierung: ").append(if (pm.isIgnoringBatteryOptimizations(packageName)) "aus für diese App" else "an (Standard)")
        return sb.toString()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun send(action: String, extra: Intent.() -> Unit = {}) {
        val i = Intent(this, MeasureService::class.java).setAction(action)
        i.extra()
        ContextCompat.startForegroundService(this, i)
    }

    private fun neededPermissions(): Array<String> {
        val l = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            l += Manifest.permission.NEARBY_WIFI_DEVICES
            l += Manifest.permission.POST_NOTIFICATIONS
        }
        if (Build.VERSION.SDK_INT >= 31) {
            l += Manifest.permission.BLUETOOTH_SCAN
            l += Manifest.permission.BLUETOOTH_ADVERTISE
            l += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT <= 32) l += Manifest.permission.ACCESS_FINE_LOCATION
        return l.toTypedArray()
    }

    private fun startMeasure() {
        val missing = neededPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 1)
            toast("Bitte Berechtigungen erlauben, dann nochmal starten")
            return
        }
        if (MeasureService.running) { toast("Läuft schon"); return }
        val label = etLabel.text.toString().trim().ifEmpty { "test" }
        val interval = etInterval.text.toString().toIntOrNull() ?: 10
        saveParams()
        send(MeasureService.A_START) {
            putExtra("label", label)
            putExtra("interval", interval)
            putExtra("p2p", cbP2p.isChecked)
            putExtra("ble", cbBle.isChecked)
            putExtra("bleMode", if (cbBleFast.isChecked) "high" else "low")
            putExtra("wakelock", cbWake.isChecked)
        }
    }

    private fun export() {
        val src = Logger.file()
        if (src == null || !src.exists() || src.length() == 0L) { toast("Noch keine Messdaten"); return }
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
        val label = etLabel.text.toString().trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "messung" }
        val out = File(dir, "messlabor_${label}_$stamp.jsonl")
        src.copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", out)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(i, "Messdaten teilen"))
    }
}
