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
import android.text.InputType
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
    private val ui = Handler(Looper.getMainLooper())

    private val refresh = object : Runnable {
        override fun run() {
            tvStatus.text = statusText()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Logger.init(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        fun text(t: String, size: Float = 16f, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        fun edit(hint: String, value: String, number: Boolean = false) = EditText(this).apply {
            this.hint = hint; setText(value); if (number) inputType = InputType.TYPE_CLASS_NUMBER
        }

        root.addView(text("WiFiDating Messlabor", 22f, true))
        root.addView(text("Misst Akku, Wi-Fi Direct, BLE und Hintergrundbetrieb. Alles bleibt lokal auf diesem Handy. Auf beiden Testhandys starten."))

        tvStatus = text("", 15f)
        root.addView(tvStatus)

        root.addView(text("Test", 18f, true))
        etLabel = edit("Name des Tests (z. B. cafe-bildschirm-aus)", "test1")
        etInterval = edit("Takt in Sekunden", "10", true)
        root.addView(etLabel); root.addView(etInterval)
        cbP2p = CheckBox(this).apply { text = "Wi-Fi Direct Suche"; isChecked = true }
        cbBle = CheckBox(this).apply { text = "Bluetooth LE senden und suchen"; isChecked = true }
        cbBleFast = CheckBox(this).apply { text = "BLE schnell scannen (mehr Akku)"; isChecked = false }
        cbWake = CheckBox(this).apply { text = "Wakelock halten (Vergleichsmessung, mehr Akku)"; isChecked = false }
        root.addView(cbP2p); root.addView(cbBle); root.addView(cbBleFast); root.addView(cbWake)
        root.addView(btn("Messung starten") { startMeasure() })
        root.addView(btn("Messung stoppen") { send(MeasureService.A_STOP) })

        root.addView(text("Marker und Verbindung", 18f, true))
        etMark = edit("Marker (z. B. 5 m, Wand dazwischen)", "")
        root.addView(etMark)
        root.addView(btn("Marker setzen") {
            send(MeasureService.A_MARK) { putExtra("label", etMark.text.toString()) }
            toast("Marker gesetzt")
        })
        root.addView(text("Verbinden: öffnet eine Wi-Fi-Direct-Verbindung zum ersten gefundenen Handy. Das andere Handy muss die Anfrage bestätigen. Danach läuft ein kurzer Test (10 Pings, 1 MB).", 14f))
        root.addView(btn("Mit erstem Peer verbinden und testen") { send(MeasureService.A_CONNECT) })

        root.addView(text("System", 18f, true))
        root.addView(btn("Akku-Optimierung für die App öffnen") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })
        root.addView(btn("App-Info öffnen (Akku, Berechtigungen)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        root.addView(text("Messdaten", 18f, true))
        root.addView(btn("Messdaten exportieren (Teilen)") { export() })
        root.addView(btn("Messdaten löschen") {
            if (MeasureService.running) toast("Erst die Messung stoppen") else { Logger.clear(); toast("Gelöscht") }
        })

        setContentView(ScrollView(this).apply { addView(root, ViewGroup.LayoutParams(-1, -2)) })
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
