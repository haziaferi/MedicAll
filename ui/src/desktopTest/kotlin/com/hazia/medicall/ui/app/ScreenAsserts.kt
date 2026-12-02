package com.hazia.medicall.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** SPEC:R115's hardest case: text at 200% on a 320 dp wide phone. */
const val LARGE_FONT_SCALE = 2f
val NARROW_WIDTH = 320.dp

/** [content] in MedicAll's theme (Albarello light), at [LARGE_FONT_SCALE] and [NARROW_WIDTH]. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.setLargeFontContent(content: @Composable () -> Unit) = setContent {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, LARGE_FONT_SCALE)) {
        MedicAllTheme(Palette.DEFAULT, dark = false) {
            Box(Modifier.width(NARROW_WIDTH)) { content() }
        }
    }
}

/**
 * No text is cut (SPEC:R115 at 200%, no `maxLines`, no ellipsis): fails on any text node whose layout
 * `hasVisualOverflow`. Draw the screen with [setLargeFontContent] first.
 *
 * A layout read through semantics is laid out at the full width it was offered, so a short line in a narrower box
 * reports `didOverflowWidth` though nothing is cut. Here a node is cut when a line ends in an ellipsis, a line's own
 * text is wider than the node's bounds, or the text is taller than them. [ScreenAssertsTest] checks the detector.
 */
fun SemanticsNodeInteractionsProvider.assertNoTextCut() {
    val texts = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        .fetchSemanticsNodes()
    assertTrue(texts.isNotEmpty(), "no text on the screen to check")
    val cut = texts.mapNotNull { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        layouts.firstOrNull()?.takeIf { it.isCutIn(node.size) }?.layoutInput?.text?.text
    }
    assertEquals(emptyList(), cut, "text cut at ${LARGE_FONT_SCALE * 100}% and $NARROW_WIDTH")
}

/** Whether this layout, drawn in a node of [bounds], loses text: see [assertNoTextCut]. */
private fun TextLayoutResult.isCutIn(bounds: IntSize): Boolean =
    didOverflowHeight || getLineBottom(lineCount - 1) > bounds.height + EDGE ||
        (0 until lineCount).any { line -> isLineEllipsized(line) || getLineRight(line) - getLineLeft(line) > bounds.width + EDGE }

/** Rounding between a layout's floats and a node's whole pixels. */
private const val EDGE = 0.5f

/** [assertNoTextCut] fails on each kind of cut text, and passes text that fits. */
@OptIn(ExperimentalTestApi::class)
class ScreenAssertsTest {
    private fun cut(content: @Composable () -> Unit) = runComposeUiTest {
        setLargeFontContent(content)
        assertFailsWith<AssertionError> { assertNoTextCut() }
    }

    @Test
    fun clippedWideLineIsCut() = cut { Text("Clipped wide word", softWrap = false, modifier = Modifier.width(40.dp)) }

    @Test
    fun ellipsizedLineIsCut() = cut { Text("An ellipsized line of text that is long", maxLines = 1, overflow = TextOverflow.Ellipsis) }

    @Test
    fun textClippedInHeightIsCut() = cut { Text("A text in a box too short for its lines", modifier = Modifier.height(10.dp)) }

    @Test
    fun fittingTextPasses() = runComposeUiTest {
        setLargeFontContent {
            Column {
                Text("Short", textAlign = TextAlign.Center)
                Text("A wrapping text over several lines of the narrow screen")
            }
        }
        assertNoTextCut()
    }
}
