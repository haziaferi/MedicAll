package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/** A profile row's birth date at 200% font in the narrow column the row leaves it at 320 dp (SPEC:R115). */
@OptIn(ExperimentalTestApi::class)
class ProfileRowTextTest {

    @Test
    fun birthDateBreaksOnlyAtAHyphen_SPEC_R115() = runComposeUiTest {
        var layout: TextLayoutResult? = null
        val text = ProfileListText.bornOn("1990-04-25")
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 2f)) {
                MedicAllTheme(Palette.ALBARELLO, dark = false) {
                    // The text column of the open row at 320 dp and 200% font, as the design check's render drew it.
                    Box(Modifier.width(110.dp)) {
                        Text(text, style = MedicAllTheme.type.caption, onTextLayout = { layout = it })
                    }
                }
            }
        }
        waitForIdle()
        val l = requireNotNull(layout)
        assertTrue(l.lineCount > 1, "the column is narrow enough to break the date")
        for (line in 0 until l.lineCount - 1) {
            val end = l.getLineEnd(line, visibleEnd = false)
            val before = text[end - 1]
            assertTrue(before == ' ' || before == '​' || before == '-', "line $line breaks inside \"${text.substring(0, end)}|${text.substring(end)}\"")
        }
    }
}
