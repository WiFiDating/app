package io.github.wifidating.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

enum class Screen { Setup, Radar, Chat, Legal }

data class Profile(val nickname: String, val emoji: String)

data class Peer(val id: String, val nickname: String, val emoji: String)

data class Message(val mine: Boolean, val text: String)

/**
 * Alles lebt nur im Arbeitsspeicher. Es gibt keine Datenbank, keine Dateien,
 * keine Einstellungen auf der Platte.
 */
class AppState : ViewModel() {

    var screen by mutableStateOf(Screen.Setup)
    var legalBack by mutableStateOf(Screen.Setup)

    var profile by mutableStateOf<Profile?>(null)
    var visible by mutableStateOf(false)
    var activePeer by mutableStateOf<Peer?>(null)

    val peers = mutableStateListOf<Peer>()
    val messages = mutableStateListOf<Message>()

    fun openLegal() {
        legalBack = screen
        screen = Screen.Legal
    }

    fun closeLegal() {
        screen = legalBack
    }

    /** Date beenden: Chat weg, zurueck zum Radar. */
    fun endDate() {
        messages.clear()
        activePeer = null
        screen = Screen.Radar
    }

    /** Alles Fluechtige loeschen (App im Hintergrund, Date vorbei). */
    fun wipeSession() {
        messages.clear()
        peers.clear()
        activePeer = null
        visible = false
        if (screen == Screen.Chat) screen = Screen.Radar
    }
}
