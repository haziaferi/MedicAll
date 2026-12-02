package com.hazia.medicall.ui.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The band of SPEC:R116: the screen's title, or the open profile's name first once two profiles are shown. */
@OptIn(ExperimentalTestApi::class)
class BandTest {

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun SemanticsNodeInteraction.style(): TextStyle {
        val layouts = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return assertNotNull(layouts.firstOrNull()).layoutInput.style
    }

    @Test
    fun oneShownProfileShowsTitle_SPEC_R116() = runComposeUiTest {
        lateinit var title: TextStyle
        setLargeFontContent {
            title = MedicAllTheme.type.title
            // One shown profile: the screen passes no name, and the band reads the screen's title alone.
            Band("Medicines and the daily log", profileName = null, onBack = null, onSettings = null)
        }
        val shown = onNodeWithText("Medicines and the daily log", useUnmergedTree = true)
        assertEquals(title.fontSize, shown.style().fontSize)
        onNodeWithText("Medicines and the daily log").assert(heading)
        assertNoTextCut()
    }

    @Test
    fun twoShownProfilesPutNameFirst_SPEC_R116() = runComposeUiTest {
        lateinit var title: TextStyle
        lateinit var caption: TextStyle
        setLargeFontContent {
            title = MedicAllTheme.type.title
            caption = MedicAllTheme.type.caption
            Band("Medicines", profileName = "Profile A with a long name", onBack = {}, onSettings = {})
        }
        val name = onNodeWithText("Profile A with a long name", useUnmergedTree = true)
        val screen = onNodeWithText("Medicines", useUnmergedTree = true)
        // The name takes the Title line; the screen's title moves to a Caption line below it.
        assertEquals(title.fontSize, name.style().fontSize)
        assertEquals(caption.fontSize, screen.style().fontSize)
        assertTrue(name.getUnclippedBoundsInRoot().bottom <= screen.getUnclippedBoundsInRoot().top)
        onNodeWithText("Profile A with a long name").assert(heading)
        assertNoTextCut()
    }

    @Test
    fun backHasLabelAnd48dp() = runComposeUiTest {
        var backs = 0
        var settings = 0
        setLargeFontContent { Band("About", profileName = null, onBack = { backs++ }, onSettings = { settings++ }) }
        onNodeWithContentDescription(BandText.back).assertHasClickAction()
            .assertWidthIsAtLeast(Space.target).assertHeightIsAtLeast(Space.target).performClick()
        onNodeWithContentDescription(BandText.settings).assertHasClickAction()
            .assertWidthIsAtLeast(Space.target).assertHeightIsAtLeast(Space.target).performClick()
        assertEquals(1, backs)
        assertEquals(1, settings)
    }
}
