package io.github.wifidating.huelle

import android.Manifest
import android.content.Context
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Funk, Etappe 1: Radar über BLE.
 * Die App sendet eine eigene Kennung (Service-UUID f00e + 4 Zufallsbytes, pro Start neu) und sucht andere.
 * Nach außen (Web) kommen nur: kurze anonyme ID, Signalstärke, Zeit. Nie Name, nie Gerätenummer.
 * Sendet auch Geräte mit der Messlabor-Kennung (f00d), damit man mit einem Handy testen kann.
 */
class Funk(private val act: Context) {
    companion object {
        val UUID_APP: UUID = UUID.fromString("0000f00e-0000-1000-8000-00805f9b34fb")
        val UUID_LAB: UUID = UUID.fromString("0000f00d-0000-1000-8000-00805f9b34fb")
        private const val WEG_MS = 20000L
    }

    private class P(val art: String) { val rssi = ArrayList<Int>(); var zuletzt = 0L; var erst = 0L; var n = 0 }

    val direkt = Direkt(act)
    private val peers = HashMap<String, P>()
    private val rnd = SecureRandom()
    private var token = ByteArray(4)
    private var salt = ByteArray(8)
    private var advCb: AdvertiseCallback? = null
    private var scanCb: ScanCallback? = null
    @Volatile var zustand = "aus"      // aus, laeuft, bt_aus, erlaubnis, fehler
    @Volatile var meldung = ""
    @Volatile var gewollt = false

    fun noetig(): Array<String> {
        val l = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) { l.add(Manifest.permission.BLUETOOTH_SCAN); l.add(Manifest.permission.BLUETOOTH_ADVERTISE); l.add(Manifest.permission.BLUETOOTH_CONNECT) }
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.NEARBY_WIFI_DEVICES) else l.add(Manifest.permission.ACCESS_FINE_LOCATION)
        return l.toTypedArray()
    }

    private fun erlaubt() = noetig().all { act.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** false = Erlaubnis fehlt, Aufrufer fragt nach und ruft erneut. */
    fun start(): Boolean {
        gewollt = true
        if (!erlaubt()) { zustand = "erlaubnis"; return false }
        if (zustand == "laeuft") return true
        val bt = act.getSystemService(BluetoothManager::class.java)?.adapter
        if (bt == null || !bt.isEnabled) { zustand = "bt_aus"; meldung = "Bluetooth ist aus."; return true }
        synchronized(peers) { peers.clear() }
        if (token.all { it == 0.toByte() }) rnd.nextBytes(token)
        rnd.nextBytes(salt)
        try {
            val adv = bt.bluetoothLeAdvertiser
            if (adv != null) {
                val cb = object : AdvertiseCallback() {
                    override fun onStartFailure(code: Int) { meldung = "Senden nicht möglich (Code $code)." }
                }
                advCb = cb
                adv.startAdvertising(
                    AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setConnectable(false).build(),
                    AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(UUID_APP)).addServiceData(ParcelUuid(UUID_APP), token).build(),
                    cb
                )
            } else meldung = "Dieses Handy kann BLE nicht senden."
            val sc = bt.bluetoothLeScanner
            if (sc != null) {
                val cb = object : ScanCallback() {
                    override fun onScanResult(type: Int, r: ScanResult) = gefunden(r)
                    override fun onScanFailed(code: Int) { zustand = "fehler"; meldung = "Suche fehlgeschlagen (Code $code)." }
                }
                scanCb = cb
                sc.startScan(
                    listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(UUID_APP)).build(), ScanFilter.Builder().setServiceUuid(ParcelUuid(UUID_LAB)).build()),
                    ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(), cb
                )
            }
            zustand = "laeuft"
            direkt.start(hex(token))
            FunkDienst.an(act)
        } catch (e: SecurityException) { zustand = "erlaubnis" }
        catch (e: Exception) { zustand = "fehler"; meldung = e.message ?: "Fehler" }
        return true
    }

    fun stop() {
        gewollt = false; halt(); direkt.stop(); token = ByteArray(4); FunkDienst.aus(act)
        zustand = "aus"
    }

    /** Pausiert ohne den Wunsch zu vergessen (App im Hintergrund). */
    fun halt() {
        val bt = act.getSystemService(BluetoothManager::class.java)?.adapter
        try { advCb?.let { bt?.bluetoothLeAdvertiser?.stopAdvertising(it) }; scanCb?.let { bt?.bluetoothLeScanner?.stopScan(it) } } catch (e: Exception) { }
        advCb = null; scanCb = null
        if (zustand == "laeuft") zustand = "aus"
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun gefunden(r: ScanResult) {
        val rec = r.scanRecord ?: return
        val tok = rec.getServiceData(ParcelUuid(UUID_APP))
        val id: String; val art: String
        if (tok != null && tok.isNotEmpty()) { id = hex(tok); art = "app" }
        else {
            // Messlabor oder Gerät ohne Kennung: nur ein Hash pro Lauf, nie die Adresse selbst
            val md = MessageDigest.getInstance("SHA-256"); md.update(salt); md.update(r.device.address.toByteArray())
            id = hex(md.digest()).substring(0, 8); art = "messlabor"
        }
        val now = System.currentTimeMillis()
        synchronized(peers) {
            val p = peers.getOrPut(id) { P(art).also { it.erst = now } }
            p.rssi.add(r.rssi); if (p.rssi.size > 6) p.rssi.removeAt(0)
            p.zuletzt = now; p.n++
        }
    }

    fun peersJson(): String {
        val now = System.currentTimeMillis(); val arr = JSONArray()
        synchronized(peers) {
            peers.entries.removeAll { now - it.value.zuletzt > WEG_MS }
            for ((id, p) in peers.entries.sortedByDescending { it.value.rssi.average() }) {
                val avg = p.rssi.average().toInt()
                arr.put(JSONObject().put("id", id).put("art", p.art).put("rssi", avg).put("vorMs", now - p.zuletzt).put("seitMs", now - p.erst).put("n", p.n).put("funk", p.art == "app" && direkt.gefunden(id))
                    .put("nah", if (avg > -60) "nah" else if (avg > -78) "mittel" else "weit"))
            }
        }
        return arr.toString()
    }

    fun statusJson(): String = JSONObject().put("zustand", zustand).put("meldung", meldung).put("eigene", hex(token)).toString()
}
