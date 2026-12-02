// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.focusRing
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

object BandText {
    const val back = "Back"
    const val settings = "Settings"
}

/**
 * The band at the top of a main screen (SPEC:R116): the main colour, running up under the status bar, 12 by 20 dp
 * padding, edged below by the accent's double rule. It carries [title] in the Title role; when two or more profiles
 * are shown on the device the screen passes [profileName], which takes the Title line while [title] moves to a
 * Caption line below it. The profile list and device settings pass no name. Text wraps and is never cut.
 *
 * Provisional (owner 2026-12-02): [onBack] draws a back arrow and [onSettings] a gear, both 48 dp and in the on-main
 * colour, until the navigation is decided.
 */
@Composable
fun Band(title: String, profileName: String?, onBack: (() -> Unit)?, onSettings: (() -> Unit)?) {
    val c = MedicAllTheme.colours
    val type = MedicAllTheme.type
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().background(c.main).windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = Space.bandHorizontal, vertical = Space.bandVertical),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) BandButton(MedicAllIcons.Phosphor.ArrowLeft, BandText.back, onBack)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                if (profileName != null) {
                    Text(profileName, style = type.title, color = c.onMain)
                    Text(title, style = type.caption, color = c.onMain)
                } else {
                    Text(title, style = type.title, color = c.onMain)
                }
            }
            if (onSettings != null) BandButton(MedicAllIcons.Phosphor.Gear, BandText.settings, onSettings)
        }
        Spacer(Modifier.height(Space.ruleInnerGap))
        Box(Modifier.fillMaxWidth().height(Space.ruleInner).background(c.accent))
        Spacer(Modifier.height(Space.ruleOuterGap))
        Box(Modifier.fillMaxWidth().height(Space.ruleOuter).background(c.accent))
    }
}

/** An icon-only action on the band: a 48 dp target, labelled for screen readers. */
@Composable
private fun BandButton(icon: DrawableResource, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.focusRing().size(Space.target)) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(Space.icon), tint = MedicAllTheme.colours.onMain)
    }
}
