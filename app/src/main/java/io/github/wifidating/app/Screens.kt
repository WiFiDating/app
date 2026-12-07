package io.github.wifidating.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AppRoot(state: AppState) {
    BackHandler(enabled = state.screen == Screen.Legal) { state.closeLegal() }
    BackHandler(enabled = state.screen == Screen.Chat) { state.endDate() }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
    ) {
        when (state.screen) {
            Screen.Setup -> SetupScreen(state)
            Screen.Radar -> RadarScreen(state)
            Screen.Chat -> ChatScreen(state)
            Screen.Legal -> LegalScreen(state)
        }
    }
}

// ---------------------------------------------------------------- Start

private val emojis = listOf("🦊", "🐙", "🌙", "🔥", "🍀", "🎧", "🦋", "⚡")

@Composable
fun SetupScreen(state: AppState) {
    var name by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf(emojis.first()) }
    var adult by remember { mutableStateOf(false) }
    val ready = adult && name.isNotBlank()

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                "WiFiDating",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Wer ist gerade hier?",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            emojis.chunked(4).forEach { rowEmojis ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    rowEmojis.forEach { e ->
                        EmojiChip(e, selected = e == emoji) { emoji = e }
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 16) name = it },
                label = { Text("Spitzname") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { adult = !adult }
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(checked = adult, onCheckedChange = null)
                Text("Ich bin 18 oder älter", style = MaterialTheme.typography.bodyLarge)
            }
        }

        BigButton("Los", enabled = ready) {
            state.profile = Profile(name.trim(), emoji)
            state.screen = Screen.Radar
        }
        LegalFooter { state.openLegal() }
    }
}

@Composable
private fun EmojiChip(e: String, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(if (selected) accent.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
            .border(2.dp, if (selected) accent else Color.Transparent, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(e, fontSize = 30.sp)
    }
}

// ---------------------------------------------------------------- Radar

@Composable
fun RadarScreen(state: AppState) {
    val profile = state.profile

    // Nur im Debug-Build: eine Test-Person, damit du den ganzen Ablauf siehst.
    val shown = if (BuildConfig.DEBUG && state.visible) {
        state.peers + Peer("demo", "Fuchs (Demo)", "🦊")
    } else {
        state.peers.toList()
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                "${profile?.emoji.orEmpty()} ${profile?.nickname.orEmpty()}",
                style = MaterialTheme.typography.titleLarge
            )
            PulseRing(active = state.visible)
            BigButton(if (state.visible) "Sichtbar · tippen zum Beenden" else "Sichtbar werden") {
                state.visible = !state.visible
            }

            if (!state.visible) {
                Text(
                    "Du bist unsichtbar.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (shown.isEmpty()) {
                Text(
                    "Noch niemand in der Nähe.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                shown.forEach { p ->
                    PeerCard(p) {
                        // TODO Bluetooth: erst Winken, Chat erst bei gegenseitigem Winken
                        state.activePeer = p
                        state.screen = Screen.Chat
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        LegalFooter { state.openLegal() }
    }
}

@Composable
fun PulseRing(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "t"
    )
    val accent = MaterialTheme.colorScheme.primary

    Canvas(Modifier.size(220.dp)) {
        val maxR = size.minDimension / 2
        val stroke = Stroke(width = 4.dp.toPx())
        drawCircle(
            color = if (active) accent else accent.copy(alpha = 0.5f),
            radius = maxR * 0.28f
        )
        if (active) {
            for (i in 0..2) {
                val p = (t + i / 3f) % 1f
                drawCircle(
                    color = accent.copy(alpha = (1f - p) * 0.8f),
                    radius = maxR * (0.28f + 0.72f * p),
                    style = stroke
                )
            }
        } else {
            drawCircle(color = accent.copy(alpha = 0.35f), radius = maxR * 0.6f, style = stroke)
            drawCircle(color = accent.copy(alpha = 0.2f), radius = maxR * 0.95f, style = stroke)
        }
    }
}

@Composable
private fun PeerCard(p: Peer, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(p.emoji, fontSize = 34.sp)
        Text(p.nickname, style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------------------------------------------------------------- Chat

@Composable
fun ChatScreen(state: AppState) {
    var input by remember { mutableStateOf("") }
    val peer = state.activePeer
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
    ) {
        Text(
            "${peer?.emoji.orEmpty()} ${peer?.nickname.orEmpty()}",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 16.dp)
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 16.dp)
        ) {
            items(state.messages) { m -> Bubble(m) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Nachricht") },
                textStyle = MaterialTheme.typography.bodyLarge,
                maxLines = 3,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val text = input.trim()
                    if (text.isNotEmpty()) {
                        // TODO Bluetooth: verschluesselt senden
                        state.messages.add(Message(mine = true, text = text))
                        input = ""
                    }
                },
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("➤", fontSize = 26.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        BigButton("Date beenden") { state.endDate() }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Bubble(m: Message) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth(),
        contentAlignment = if (m.mine) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Text(
            text = m.text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (m.mine) scheme.onPrimary else scheme.onSurface,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(if (m.mine) scheme.primary else scheme.surface)
                .padding(horizontal = 18.dp, vertical = 12.dp)
        )
    }
}

// ---------------------------------------------------------------- Rechtliches

private const val LEGAL_TEXT = """Datenschutz in Kürze

Diese App hat keine Internet-Berechtigung und sendet nichts an Server.
Chats und Sitzungsdaten liegen nur im Arbeitsspeicher und werden gelöscht, wenn das Date endet oder die App in den Hintergrund geht.
Es werden keine Standortdaten gelesen oder gespeichert.

Altersangabe

Die Nutzung ist ab 18 Jahren vorgesehen.

Impressum

[PLATZHALTER: Name, ladungsfähige Anschrift und E-Mail-Adresse hier eintragen.]

Haftung

[PLATZHALTER: Hinweise zur Haftung und zur Nutzung hier eintragen.]"""

@Composable
fun LegalScreen(state: AppState) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
    ) {
        Text(
            "Rechtliches",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 16.dp, bottom = 16.dp)
        )
        Text(
            LEGAL_TEXT,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Start,
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        )
        Spacer(Modifier.height(12.dp))
        BigButton("Zurück") { state.closeLegal() }
        Spacer(Modifier.height(12.dp))
    }
}
