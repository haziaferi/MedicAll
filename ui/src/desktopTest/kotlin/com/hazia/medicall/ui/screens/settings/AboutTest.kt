package com.hazia.medicall.ui.screens.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Spec
import com.hazia.medicall.ui.theme.ThirdPartyNotices
import kotlin.test.Test
import kotlin.test.assertEquals

/** About: what MedicAll is (SPEC:R01), its version, and the licences of what it bundles. */
@OptIn(ExperimentalTestApi::class)
class AboutTest {

    private val io = StepDispatcher()

    private fun gate() = Gate(FakeDevice(), io).apply {
        push(Screen.Settings)
        push(Screen.About)
    }

    @Test
    fun purposeTextIsVerbatim_SPEC_R01() = runComposeUiTest {
        val english = Spec.table("R01", listOf("Language", "Text")).single { it[0] == "English" }[1]
        assertEquals(english.removeSurrounding("\""), AboutText.purpose)
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { About(gate()) } }
        waitForIdle()
        onNodeWithText(AboutText.purpose).assertExists()
    }

    @Test
    fun listsLicences() = runComposeUiTest {
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { About(gate()) } }
        waitForIdle()
        for (notice in ThirdPartyNotices.all) {
            onNodeWithText(notice.work).assertExists()
            onNodeWithText(AboutText.licence(notice)).assertExists()
        }
    }

    @Test
    fun showsVersionGiven() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalVersionName provides "0.2.0") {
                MedicAllTheme(Palette.DEFAULT, dark = false) { About(gate()) }
            }
        }
        waitForIdle()
        onNodeWithText(AboutText.version("0.2.0")).assertExists()
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val gate = gate()
        setLargeFontContent { CompositionLocalProvider(LocalVersionName provides "0.2.0") { About(gate) } }
        waitForIdle()
        assertNoTextCut()
    }
}
