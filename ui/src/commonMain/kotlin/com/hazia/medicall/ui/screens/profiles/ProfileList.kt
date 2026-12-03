// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.ProfileView
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllShapes
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.PillShape
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.coloursOf
import com.hazia.medicall.ui.theme.focusRing
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

object ProfileListText {
    const val title = "Profiles"
    const val addProfile = "Add profile"
    const val isOpen = "Open now"
    const val hidden = "Not shown on this device"
    const val chooseFolder = "Which sync folder holds it?"
    const val foldersUnread = "Couldn't read the sync folders. Add profile tries again."
    fun addTo(folder: String) = "Add a profile to $folder"
    fun settingsOf(name: String) = "Settings of $name"
    /**
     * "Born 1990-04-25". A zero-width space after each hyphen lets a narrow column (200% font at 320 dp) break the
     * date there, not inside the year ("199" / "0-04-25"); it is not drawn, and a screen reader skips it.
     */
    fun bornOn(date: String) = "Born ${date.replace("-", "-\u200B")}"
}

/**
 * The profiles on this device, in the device palette, the band with its title only (SPEC:R116). Grouped by sync folder
 * when more than one is open (SPEC:R110). A tap opens a shown profile and returns Home; a hidden one opens its detail,
 * where it can be shown again. The open profile is marked with the Check icon on the secondary container. "Add profile"
 * is last, and asks for the folder when more than one is open.
 */
@Composable
fun ProfileList(gate: Gate) {
    val c = MedicAllTheme.colours
    val actions = rememberProfileActions(gate)
    val profiles by gate.profiles.collectAsState()
    val open by gate.openProfile.collectAsState()
    LaunchedEffect(profiles) { actions.loadFolders() }
    val openFolders = actions.folders.filter { it.open }
    val grouped = openFolders.size > 1
    val atBase = gate.stack.size <= 1
    var choosingFolder by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())) {
        Band(
            ProfileListText.title,
            profileName = null,
            onBack = if (atBase) null else ({ gate.back() }),
            onSettings = if (atBase) ({ gate.push(Screen.Settings) }) else null,
        )
        Column(Modifier.padding(Space.screenMargin), verticalArrangement = Arrangement.spacedBy(Space.steps(2))) {
            val groups: List<Pair<String?, List<ProfileView>>> =
                if (grouped) {
                    openFolders.map { f -> f.label to profiles.filter { it.ref.folderId == f.id } } +
                        listOf(null to profiles.filter { p -> openFolders.none { it.id == p.ref.folderId } })
                } else {
                    listOf(null to profiles)
                }
            for ((label, members) in groups) {
                if (label != null) {
                    Text(
                        label,
                        style = MedicAllTheme.type.heading,
                        color = c.text,
                        modifier = Modifier.padding(top = Space.steps(3)).semantics { heading() },
                    )
                }
                for (p in members) {
                    ProfileRow(p, isOpen = p.ref == open, onTap = {
                        if (p.shown) gate.open(p.ref) else gate.push(Screen.ProfileDetail(p.ref))
                    }, onSettings = { gate.push(Screen.ProfileDetail(p.ref)) })
                }
            }
            if (actions.foldersFailed) Refusal(ProfileListText.foldersUnread)
            ActionRow(MedicAllIcons.Phosphor.UserPlus, ProfileListText.addProfile) {
                fun addTo(open: List<FolderView>) {
                    when {
                        open.size == 1 -> gate.push(Screen.NewProfile(open.single().id))
                        open.size > 1 -> choosingFolder = !choosingFolder
                    }
                }
                // The folders not read yet, or their read failed: read them, then go on, never guessing the folder.
                if (openFolders.isEmpty()) {
                    actions.loadFolders(where = Screen.Profiles) { all -> addTo(all.filter { it.open }) }
                } else {
                    addTo(openFolders)
                }
            }
            if (choosingFolder && openFolders.size > 1) {
                Text(ProfileListText.chooseFolder, style = MedicAllTheme.type.body, color = c.text)
                for (f in openFolders) {
                    ActionRow(MedicAllIcons.Phosphor.Folder, ProfileListText.addTo(f.label)) { gate.push(Screen.NewProfile(f.id)) }
                }
            }
        }
    }
}

/** One profile: its initial on a circle of its own main colour, its name, its birth date, and the gear to its detail. */
@Composable
private fun ProfileRow(p: ProfileView, isOpen: Boolean, onTap: () -> Unit, onSettings: () -> Unit) {
    val c = MedicAllTheme.colours
    val own = coloursOf(p.palette, c.dark)
    Row(
        Modifier.fillMaxWidth().clip(MedicAllShapes.medium).background(if (isOpen) c.secondaryContainer else c.card),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).focusRing().clickable(onClick = onTap).heightIn(min = Space.target)
                .padding(horizontal = Space.steps(3), vertical = Space.steps(2)),
            horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.defaultMinSize(Space.steps(10), Space.steps(10)).clip(PillShape).background(own.main)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    initialOf(p.name),
                    style = MedicAllTheme.type.label,
                    color = own.onMain,
                    modifier = Modifier.padding(Space.steps(1)),
                )
            }
            Column(Modifier.weight(1f)) {
                // On the open row's container every line takes the text colour (SPEC:R122): muted text there falls
                // under 7:1 (6.55:1 light, 4.80:1 dark in Albarello).
                val secondary = if (isOpen) c.text else c.mutedText
                Text(p.name, style = MedicAllTheme.type.body, color = c.text)
                p.birthDate?.let { Text(ProfileListText.bornOn(it), style = MedicAllTheme.type.caption, color = secondary) }
                if (!p.shown) Text(ProfileListText.hidden, style = MedicAllTheme.type.caption, color = secondary)
            }
            if (isOpen) {
                Icon(painterResource(MedicAllIcons.Phosphor.Check), ProfileListText.isOpen, Modifier.size(Space.icon), tint = c.text)
            }
        }
        IconButton(onClick = onSettings, modifier = Modifier.focusRing().size(Space.target)) {
            Icon(painterResource(MedicAllIcons.Phosphor.Gear), ProfileListText.settingsOf(p.name), Modifier.size(Space.icon), tint = c.text)
        }
    }
}

/** The first character of [name], whole even when it takes two UTF-16 units; "?" for a blank name. */
internal fun initialOf(name: String): String {
    val n = name.trim()
    if (n.isEmpty()) return "?"
    val len = if (n[0].isHighSurrogate() && n.length > 1) 2 else 1
    return n.take(len).uppercase()
}

/** A row that does one thing: an icon and its words in the link colour, a 48 dp target at least. */
@Composable
internal fun ActionRow(icon: DrawableResource, words: String, onClick: () -> Unit) {
    val c = MedicAllTheme.colours
    Row(
        Modifier.fillMaxWidth().focusRing().clickable(onClick = onClick).heightIn(min = Space.target)
            .padding(horizontal = Space.steps(3), vertical = Space.steps(2)),
        horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(Space.icon), tint = c.link)
        Text(words, style = MedicAllTheme.type.body, color = c.link, modifier = Modifier.weight(1f))
    }
}
