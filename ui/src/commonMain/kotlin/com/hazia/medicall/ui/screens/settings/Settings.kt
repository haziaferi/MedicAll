// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.focusRing
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

object SettingsText {
    const val title = "Settings"
    const val profiles = "Profiles"
    const val syncFolders = "Sync folders"
    const val appLock = "App lock"
    const val about = "About MedicAll"
}

/**
 * The device's settings (owner 2026-12-02, Question 5: the band's Gear opens this list; no bottom bar): a band titled
 * Settings with no profile name (SPEC:R116), and one row each for Profiles, Sync folders, App lock and About.
 */
@Composable
fun Settings(gate: Gate) {
    SettingsScreen(gate, SettingsText.title) {
        Column {
            SettingsRow(SettingsText.profiles, MedicAllIcons.Phosphor.List) { gate.pushFrom(Screen.Settings, Screen.Profiles) }
            SettingsRow(SettingsText.syncFolders, MedicAllIcons.Phosphor.ArrowsClockwise) { gate.pushFrom(Screen.Settings, Screen.SyncFolders) }
            SettingsRow(SettingsText.appLock, MedicAllIcons.Phosphor.Lock) { gate.pushFrom(Screen.Settings, Screen.LockSettings) }
            SettingsRow(SettingsText.about, MedicAllIcons.Phosphor.Info) { gate.pushFrom(Screen.Settings, Screen.About) }
        }
    }
}

/**
 * Opens [to] only while [from] is the screen on top: a second tap that lands before the screen changes (a double tap)
 * opens nothing more, so one Back always returns to [from].
 */
internal fun Gate.pushFrom(from: Screen, to: Screen) {
    if (stack.lastOrNull() == from) push(to)
}

/** A row of the list: a target of 48 dp or more, an icon, the words and a caret; one button for screen readers. */
@Composable
private fun SettingsRow(label: String, icon: DrawableResource, onClick: () -> Unit) {
    val c = MedicAllTheme.colours
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.target).focusRing()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.screenMargin, vertical = Space.steps(3)),
        horizontalArrangement = Arrangement.spacedBy(Space.steps(4)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(Space.icon), tint = c.text)
        Text(label, style = MedicAllTheme.type.body, color = c.text, modifier = Modifier.weight(1f))
        Icon(painterResource(MedicAllIcons.Phosphor.CaretRight), contentDescription = null, Modifier.size(Space.icon), tint = c.mutedText)
    }
}

/**
 * A device settings screen: the band titled [title] with no profile name (SPEC:R116), a back arrow above the stack's
 * base or the gear at the base (Sync folders is the base when every folder is out of reach, SPEC:R16), then [content]
 * on the ground, scrolling and above the keyboard. [onBack], when given, takes the back arrow's place.
 */
@Composable
internal fun SettingsScreen(
    gate: Gate,
    title: String,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val atBase = gate.stack.size <= 1
    Column(Modifier.fillMaxSize().background(MedicAllTheme.colours.ground).imePadding().verticalScroll(rememberScrollState())) {
        Band(
            title,
            profileName = null,
            onBack = onBack ?: if (atBase) null else ({ gate.back() }),
            onSettings = if (atBase && onBack == null) ({ gate.push(Screen.Settings) }) else null,
        )
        Column(
            Modifier.fillMaxWidth().padding(vertical = Space.steps(4)),
            verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
            content = content,
        )
    }
}

/** Words with an icon before them, in [colour]; a polite live region when [live] (errors and results). */
@Composable
internal fun IconLine(
    icon: DrawableResource,
    words: String,
    colour: Color,
    live: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.semantics(mergeDescendants = true) { if (live) liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Space.steps(2)),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(Space.icon), tint = colour)
        Text(words, style = MedicAllTheme.type.body, color = colour, modifier = Modifier.weight(1f))
    }
}

/** The primary (filled) button, full width. */
@Composable
internal fun PrimaryButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    FocusRingTarget { m ->
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = m.fillMaxWidth().heightIn(min = Space.target),
            shape = MedicAllComponents.buttonShape,
            colors = MedicAllComponents.buttonColours(),
        ) { Text(label) }
    }
}

/** A secondary (outlined) button, full width. */
@Composable
internal fun SecondaryButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    FocusRingTarget { m ->
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = m.fillMaxWidth().heightIn(min = Space.target),
            shape = MedicAllComponents.buttonShape,
            colors = MedicAllComponents.secondaryButtonColours(),
            border = MedicAllComponents.secondaryButtonBorder(enabled),
        ) { Text(label) }
    }
}
