package app.foyer.tv.home.onboarding

import app.foyer.protocol.tr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.HomeModule
import app.foyer.tv.home.R
import app.foyer.tv.home.settings.startSafely
import app.foyer.tv.home.ui.FoyerButton
import app.foyer.tv.home.ui.FoyerTheme
import app.foyer.tv.home.ui.FoyerType
import app.foyer.tv.home.ui.LocalAccent
import app.foyer.tv.home.ui.Wallpaper
import app.foyer.tv.home.ui.parseAccent

/** First start: 1) accessibility service for the Home key, 2) optional phone pairing. */
class OnboardingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { app.foyer.tv.core.Localized { OnboardingScreen(onDone = ::complete) } }
    }

    private fun complete() {
        HomeModule.prefs.onboardingDone = true
        finish()
    }
}

@Composable
private fun OnboardingScreen(onDone: () -> Unit) {
    val config by FoyerGraph.configStore.config.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler { if (step > 0) step-- else onDone() }

    FoyerTheme(parseAccent(config.accentColor)) {
        Box(Modifier.fillMaxSize()) {
            Wallpaper(config.wallpaper)
            Row(
                Modifier.fillMaxSize().padding(
                    horizontal = FoyerTokens.OverscanHorizontal * 2,
                    vertical = FoyerTokens.OverscanVertical,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(0.42f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.foyer_door_art), null, Modifier.size(300.dp))
                }
                Spacer(Modifier.width(40.dp))
                Box(Modifier.weight(0.58f)) {
                    AnimatedContent(
                        targetState = step,
                        transitionSpec = {
                            (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { it / 12 }) togetherWith fadeOut(tween(140))
                        },
                        label = "step",
                    ) { s ->
                        when (s) {
                            0 -> AccessibilityStep(onNext = { step = 1 })
                            else -> PairingStep(onDone = onDone)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepFrame(
    index: Int,
    title: String,
    body: String,
    content: @Composable () -> Unit,
) {
    Column(Modifier.widthIn(max = 560.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(2) { i ->
                Box(
                    Modifier.size(if (i == index) 22.dp else 8.dp, 8.dp).clip(RoundedCornerShape(4.dp))
                        .background(if (i == index) LocalAccent.current else Color.White.copy(alpha = 0.25f)),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(tr("Schritt ${index + 1} von 2", "Step ${index + 1} of 2"), style = FoyerType.Small)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = FoyerType.Title)
        Spacer(Modifier.height(10.dp))
        Text(body, style = FoyerType.BodyMuted)
        Spacer(Modifier.height(18.dp))
        content()
    }
}

@Composable
private fun AccessibilityStep(onNext: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled by FoyerGraph.homeTakeover.serviceEnabled.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    StepFrame(
        0,
        tr("Home-Taste übernehmen", "Take over the Home button"),
        tr("Dafür braucht Foyer die Bedienungshilfe „Foyer“. Sie erkennt, welche App vorne ist, und lässt dein Handy Text eingeben. Nichts verlässt dein Heimnetz.",
            "For this, Foyer needs the accessibility service \"Foyer\". It sees which app is in front and lets your phone type text. Nothing leaves your home network."),
    ) {
        if (!enabled) {
            listOf(
                tr("„Einstellungen öffnen“ wählen", "Choose \"Open settings\""),
                tr("Falls nötig: Geräteeinstellungen → Bedienungshilfen", "If needed: Device Preferences → Accessibility"),
                tr("In der Liste „Foyer“ auswählen", "Select \"Foyer\" in the list"),
                tr("Einschalten, Android-Warnung bestätigen", "Turn it on and confirm Android's warning with OK"),
                tr("Mit der Zurück-Taste hierher zurückkehren", "Come back here with the Back button"),
            ).forEachIndexed { i, text -> NumberedLine(i + 1, text) }
            Spacer(Modifier.height(10.dp))
            Text(
                tr("Andere Launcher (z. B. Projectivy) und Tasten-Apps (z. B. Button Mapper) können stören. Schalte sie in derselben Liste aus.",
                    "Other launchers (e.g. Projectivy) and button apps (e.g. Button Mapper) can get in the way. Switch them off in the same list."),
                style = FoyerType.Small,
            )
            Spacer(Modifier.height(12.dp))
        }
        StatusChip(enabled)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (enabled) {
                FoyerButton(tr("Weiter", "Next"), primary = true, onClick = onNext, modifier = Modifier.focusRequester(first))
            } else {
                FoyerButton(
                    tr("Einstellungen öffnen", "Open settings"),
                    primary = true,
                    modifier = Modifier.focusRequester(first),
                    onClick = {
                        context.startSafely(
                            FoyerGraph.homeTakeover.accessibilitySettingsIntent(),
                            tr("Die Einstellungen für Bedienungshilfen lassen sich nicht öffnen.", "The accessibility settings cannot be opened."),
                        )
                    },
                )
                FoyerButton(tr("Später", "Later"), onClick = onNext)
            }
        }
    }
    LaunchedEffect(enabled) { runCatching { first.requestFocus() } }
}

@Composable
private fun PairingStep(onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val paired by FoyerGraph.link.pairedDevices.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    StepFrame(
        1,
        tr("Mit dem Handy koppeln (optional)", "Pair with your phone (optional)"),
        tr("Mit der App „Foyer Companion“ ordnest du Reihen, tippst Text am Handy und schickst Dateien oder ", "With the \"Foyer Companion\" app you arrange rows, type text on your phone and send files or ") +
            tr("Hintergrundbilder. Ohne Konto, nur im Heimnetz. Die App gibt es für Android. Mit iPhone oder ohne Handy überspringst du den Schritt: Alles Wichtige geht auch am Fernseher.", "wallpapers. No account, home network only. The app is for Android. With an iPhone or without a phone, skip this step: everything important also works on the TV."),
    ) {
        if (paired.isNotEmpty()) {
            StatusChip(true, okText = tr("Gekoppelt mit ${paired.first().name}", "Paired with ${paired.first().name}"))
            Spacer(Modifier.height(26.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (paired.isEmpty()) {
                FoyerButton(tr("Jetzt koppeln", "Pair now"), primary = true, modifier = Modifier.focusRequester(first), onClick = {
                    context.startSafely(
                        FoyerGraph.link.pairingIntent(context),
                        tr("Die Kopplung ist in dieser Version noch nicht verfügbar.", "Pairing is not available in this version yet."),
                    )
                })
                FoyerButton(tr("Überspringen", "Skip"), onClick = onDone)
            } else {
                FoyerButton(tr("Fertig", "Done"), primary = true, modifier = Modifier.focusRequester(first), onClick = onDone)
            }
        }
    }
    LaunchedEffect(paired.isEmpty()) { runCatching { first.requestFocus() } }
}

@Composable
private fun NumberedLine(n: Int, text: String) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) { Text("$n", style = FoyerType.Small.copy(color = FoyerTokens.Text)) }
        Spacer(Modifier.width(14.dp))
        Text(text, style = FoyerType.Body)
    }
}

@Composable
private fun StatusChip(ok: Boolean, okText: String = tr("Bedienungshilfe ist aktiv", "Accessibility service is on")) {
    val color = if (ok) Color(0xFF7BD389) else FoyerTokens.TextMuted
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.3f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Text(if (ok) okText else tr("Noch nicht aktiv", "Not on yet"), style = FoyerType.Small.copy(color = FoyerTokens.Text))
    }
}
