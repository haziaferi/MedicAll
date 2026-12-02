package com.hazia.medicall.ui.app

import com.hazia.medicall.ui.theme.ROOT
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A PIN, passphrase or "DELETE" field is held in `remember { TextFieldState() }`, so it never reaches saved state:
 * in a file that holds such a field, `rememberSaveable` and `rememberTextFieldState` do not appear at all.
 */
class NoSaveableSecretTest {

    /** What marks a field as secret: a masked keyboard or field, or the word typed to confirm a deletion. */
    private val secretField = Regex(
        """KeyboardType\.(?:NumberPassword|Password)\b|TextObfuscationMode|SecureTextField|PasswordVisualTransformation|"DELETE""""
    )
    private val saveable = Regex("""\brememberSaveable\b|\brememberTextFieldState\b""")

    private fun violations(name: String, text: String): List<String> =
        if (!secretField.containsMatchIn(text)) emptyList()
        else text.lines().withIndex().filter { saveable.containsMatchIn(it.value) }.map { "$name:${it.index + 1}: ${it.value.trim()}" }

    @Test
    fun secretFieldsAreNotSaveable() {
        // The scan finds what it guards against, and passes what is allowed.
        val saved = """
            val pin = rememberTextFieldState()
            SecureTextField(pin, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        """.trimIndent()
        assertEquals(1, violations("sample", saved).size)
        assertEquals(1, violations("sample", "var typed by rememberSaveable { mutableStateOf(\"\") }\nif (typed == \"DELETE\") {}").size)
        assertEquals(emptyList(), violations("sample", "val pin = remember { TextFieldState() }\nSecureTextField(pin)"))
        assertEquals(emptyList(), violations("sample", "var step by rememberSaveable { mutableIntStateOf(1) }"))

        val sources = File(ROOT, "ui/src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.path.replace('\\', '/').contains("/desktopTest/") }
            .toList()
        assertTrue(sources.any { it.path.replace('\\', '/').endsWith("ui/app/Root.kt") }, "the scan reads the screens")
        val found = sources.flatMap { violations(ROOT.toPath().relativize(it.toPath()).toString(), it.readText()) }
        assertEquals(emptyList(), found)
    }
}
