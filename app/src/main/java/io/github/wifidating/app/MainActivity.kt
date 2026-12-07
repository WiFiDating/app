package io.github.wifidating.app

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {

    private val state: AppState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keine Screenshots, keine Vorschau im App-Wechsler.
        // In Debug-Builds aus, damit du Screenshots zum Testen machen kannst.
        if (!BuildConfig.DEBUG) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            WiFiDatingTheme {
                AppRoot(state)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Sobald die App den Vordergrund verlaesst, ist die Sitzung weg.
        if (!isChangingConfigurations) {
            state.wipeSession()
        }
    }
}
