// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.lock

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.ui.app.FingerprintPort
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.focusRing
import org.jetbrains.compose.resources.painterResource

object ForgotPinText {
    const val title = "Remove a forgotten PIN"
    const val words =
        "Type the passphrase of a sync folder this phone uses. The PIN is removed and fingerprint unlock is turned off. Your records stay as they are."
    const val passphrase = "Passphrase"
    const val show = "Show passphrase"
    const val hide = "Hide passphrase"
    const val remove = "Remove PIN"
    const val back = "Back to PIN"

    /** A passphrase that opens no joined folder; it counts as a wrong PIN (SPEC:R11). */
    fun wrong(triesLeft: Int) =
        "That passphrase doesn't open a sync folder on this phone. $triesLeft ${if (triesLeft == 1) "try" else "tries"} left before a wait."

    const val wrongNoTries = "That passphrase doesn't open a sync folder on this phone. That was the last free try, so there is a wait."

    /** A wrong passphrase after the free tries: each starts a longer wait (SPEC:R11). */
    const val wrongWait = "That passphrase doesn't open a sync folder on this phone. There is a wait before the next try."
}

/** The passphrase's keyboard: masked text, with Done submitting. */
private val PassphraseKeyboard = KeyboardOptions(
    keyboardType = KeyboardType.Password,
    imeAction = ImeAction.Done,
    autoCorrectEnabled = false,
)

/**
 * Forgot PIN (SPEC:R11): the passphrase of any sync folder the device joins removes the PIN and forgets the
 * fingerprint. A wrong passphrase counts as a wrong PIN and is shown the same way, in the text colour (SPEC:R119).
 * [onBack] returns to the PIN.
 */
@Composable
internal fun ForgotPin(model: LockModel, port: FingerprintPort?, onBack: () -> Unit) {
    val c = MedicAllTheme.colours
    val passphrase = remember { TextFieldState() }
    var shown by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!model.waiting) focus.requestFocus() }
    LaunchedEffect(model.waitEnds) { if (model.waitEnds > 0 && !model.waiting) focus.requestFocus() }

    LockColumn {
        Text(ForgotPinText.title, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
        Text(ForgotPinText.words, style = MedicAllTheme.type.body, color = c.text)
        OutlinedSecureTextField(
            state = passphrase,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            enabled = !model.waiting,
            textStyle = MedicAllTheme.type.body,
            label = { Text(ForgotPinText.passphrase) },
            trailingIcon = {
                IconButton(onClick = { shown = !shown }, modifier = Modifier.focusRing().size(Space.target)) {
                    Icon(
                        painterResource(if (shown) MedicAllIcons.Phosphor.EyeSlash else MedicAllIcons.Phosphor.Eye),
                        contentDescription = if (shown) ForgotPinText.hide else ForgotPinText.show,
                        modifier = Modifier.size(Space.icon),
                    )
                }
            },
            textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            keyboardOptions = PassphraseKeyboard,
            onKeyboardAction = { model.removePin(passphrase, port) },
            colors = MedicAllComponents.textFieldColours(),
        )
        LockMessages(model)
        FocusRingTarget { m ->
            Button(
                onClick = { model.removePin(passphrase, port) },
                modifier = m.fillMaxWidth().heightIn(min = Space.target),
                enabled = !model.waiting && !model.busy,
                shape = MedicAllComponents.buttonShape,
                colors = MedicAllComponents.buttonColours(),
            ) { Text(ForgotPinText.remove) }
        }
        FocusRingTarget { m ->
            OutlinedButton(
                onClick = onBack,
                modifier = m.fillMaxWidth().heightIn(min = Space.target),
                shape = MedicAllComponents.buttonShape,
                colors = MedicAllComponents.secondaryButtonColours(),
                border = MedicAllComponents.secondaryButtonBorder(enabled = true),
            ) { Text(ForgotPinText.back) }
        }
    }
}
