package com.hazia.medicall.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.assertEquals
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
 * reports `didOverflowWidth` though nothing is cut; a width overflow counts here only when a line's own text is wider
 * than the node, or ends in an ellipsis. A height overflow always counts.
 */
fun SemanticsNodeInteractionsProvider.assertNoTextCut() {
    val texts = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        .fetchSemanticsNodes()
    assertTrue(texts.isNotEmpty(), "no text on the screen to check")
    val cut = texts.mapNotNull { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        layouts.firstOrNull()?.takeIf { it.isCut() }?.layoutInput?.text?.text
    }
    assertEquals(emptyList(), cut, "text cut at ${LARGE_FONT_SCALE * 100}% and $NARROW_WIDTH")
}

/** Whether [TextLayoutResult.hasVisualOverflow] reports a real cut: see [assertNoTextCut]. */
internal fun TextLayoutResult.isCut(): Boolean =
    didOverflowHeight || (hasVisualOverflow && (0 until lineCount).any { line ->
        isLineEllipsized(line) || getLineRight(line) - getLineLeft(line) > size.width + 0.5f
    })
