// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.theme.MedicAllShapes
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Notice
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.ThirdPartyNotices

object AboutText {
    const val title = "About"

    /** SPEC:R01's English text, verbatim. */
    const val purpose = "MedicAll is a safe place to gather all medical information, for one or more people. It covers " +
        "a broad range, from keeping track of medicines and doctor's appointments to logging symptoms and test results. " +
        "All information is encrypted on the device and in backups, and MedicAll connects to the internet only when you " +
        "ask it to update the medicine list. Its charts can show several events and symptoms at once, for anyone who " +
        "wants a visual picture of possible correlations and patterns. None of this is medical advice and must not be " +
        "treated as such. Always consult your doctor and seek advice from a professional."

    const val licences = "Licences"
    const val licencesWords = "MedicAll includes these works by others. Their licence texts come with the app."

    fun version(name: String): String = "Version $name"

    fun licence(notice: Notice): String = "${notice.licence}. ${notice.source}"
}

/** The app's version name ("0.2.0"), provided by the app's caller from its build; null leaves the line out. */
val LocalVersionName = staticCompositionLocalOf<String?> { null }

/**
 * About: the band, what MedicAll is in SPEC:R01's words verbatim, the version name ([LocalVersionName]), and the
 * licences of the works the app bundles ([ThirdPartyNotices.all]).
 */
@Composable
fun About(gate: Gate) {
    val c = MedicAllTheme.colours
    val type = MedicAllTheme.type
    val version = LocalVersionName.current
    SettingsScreen(gate, AboutText.title) {
        Column(
            Modifier.padding(horizontal = Space.screenMargin),
            verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
        ) {
            Text(AboutText.purpose, style = type.body, color = c.text)
            if (version != null) Text(AboutText.version(version), style = type.body, color = c.mutedText)
            Text(AboutText.licences, style = type.heading, color = c.text, modifier = Modifier.semantics { heading() })
            Text(AboutText.licencesWords, style = type.body, color = c.text)
            for (notice in ThirdPartyNotices.all) {
                Column(
                    Modifier.fillMaxWidth().background(c.card, MedicAllShapes.medium).padding(Space.cardPadding)
                        .semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(Space.steps(1)),
                ) {
                    Text(notice.work, style = type.body, color = c.text)
                    Text(AboutText.licence(notice), style = type.caption, color = c.mutedText)
                }
            }
        }
    }
}
