package us.stiffler.smoot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import us.stiffler.smoot.core.CpiUpdater
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the real screen on the JVM: type a query, check the result, save screenshots. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class UnitsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun haveField() = rule.onNode(hasText("You have"))
    private fun wantField() = rule.onNode(hasText("You want"))

    @Test
    fun convertsAndRecordsHistory() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        rule.onRoot().captureRoboImage("screenshots/01_empty.png")

        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("91.44 cm"), 10_000)
        rule.onNode(hasText("(1 / 0.010936133) cm")).assertExists()
        wantField().performImeAction()
        rule.waitUntilAtLeastOneExists(hasText("3 ft  →  cm"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/02_conversion.png")

        haveField().performTextReplacement("tempF(75)")
        wantField().performTextReplacement("tempC")
        rule.waitUntilAtLeastOneExists(hasText("tempC(23.888889)"), 10_000)
        wantField().performImeAction()

        haveField().performTextReplacement("1 mile")
        wantField().performTextReplacement("ft;in")
        rule.waitUntilAtLeastOneExists(hasText("5280 ft"), 10_000)
        wantField().performImeAction()

        haveField().performTextReplacement("newton")
        wantField().performTextReplacement("")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        rule.onNode(hasText("1 kg m / s^2")).assertExists()
        rule.onRoot().captureRoboImage("screenshots/03_definition.png")

        haveField().performTextReplacement("3 kg")
        wantField().performTextReplacement("m")
        rule.waitUntilAtLeastOneExists(hasText("Conformability error: kg vs m"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/04_conformability.png")

        haveField().performTextReplacement("furlong")
        wantField().performTextReplacement("")
        rule.onNode(hasText("Compatible units")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Units compatible with furlong"), 10_000)
        rule.onNode(hasText("Filter")).performTextInput("parsec")
        rule.waitUntilAtLeastOneExists(hasText("parsec"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/06_compatible_units.png")
        rule.onNode(hasText("au / tan(arcsec)")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("6.5194109e-15 parsec", substring = true), 10_000)

        // An error appears under the field without changing its height or moving what follows.
        val haveBefore = haveField().fetchSemanticsNode().boundsInRoot
        val wantBefore = wantField().fetchSemanticsNode().boundsInRoot
        haveField().performTextReplacement("3 ft +")
        rule.waitUntilAtLeastOneExists(hasText("Parse error (at character 6)"), 10_000)
        assertEquals(haveBefore, haveField().fetchSemanticsNode().boundsInRoot)
        assertEquals(wantBefore, wantField().fetchSemanticsNode().boundsInRoot)
        // The error is shown once, under the field, not again in a result card.
        rule.onNode(hasText("Error in", substring = true)).assertDoesNotExist()
        rule.onRoot().captureRoboImage("screenshots/05_parse_error.png")
    }

    @Test
    fun searchesUnitsAndFillsTheFieldItWasOpenedFrom() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("2 brgallon")

        rule.onNode(hasContentDescription("Search units for You want")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Search units for “You want”"), 10_000)
        rule.onNode(hasText("Unit name contains")).performTextInput("gallon")
        rule.waitUntilAtLeastOneExists(hasText("usgallon") and hasText("231 in^3"), 10_000)
        rule.onNode(hasText("brgallon") and hasText("4.54609 l")).assertExists() // name and definition
        rule.onRoot().captureRoboImage("screenshots/07_search.png")

        rule.onNode(hasText("usgallon") and hasText("231 in^3")).performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Search units for “You want”")).fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasSetTextAction() and hasText("usgallon")).assertExists()
        rule.onNode(hasSetTextAction() and hasText("2 brgallon")).assertExists()
        rule.waitUntilAtLeastOneExists(hasText("2.4018999 usgallon"), 10_000)

        // Opened from "You have", the pick replaces "You have" instead.
        rule.onNode(hasContentDescription("Search units for You have")).performClick()
        rule.onNode(hasText("Unit name contains")).performTextInput("fortnight")
        rule.waitUntilAtLeastOneExists(hasText("fortnight") and hasText("14 day"), 10_000)
        rule.onNode(hasText("fortnight") and hasText("14 day")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("fortnight"), 10_000)
        rule.onNode(hasSetTextAction() and hasText("usgallon")).assertExists()
    }

    @Test
    fun digitsSettingChangesResultsAndPersists() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.010936133) cm"), 10_000)

        rule.onNode(hasContentDescription("Settings")).performClick()
        // "Reset to 8" is always there, disabled at the default, so the layout never shifts.
        val reset = rule.onNode(hasText("Reset to 8"))
        reset.assertIsNotEnabled()
        reset.performScrollTo()
        rule.onRoot().captureRoboImage("screenshots/08a_digits_default.png")
        val sliderBefore = rule.onNode(hasContentDescription("Significant digits")).fetchSemanticsNode().boundsInRoot
        rule.onNode(hasContentDescription("Significant digits")).performSemanticsAction(SemanticsActions.SetProgress) { it(4f) }
        reset.assertIsEnabled()
        assertEquals(sliderBefore, rule.onNode(hasContentDescription("Significant digits")).fetchSemanticsNode().boundsInRoot)
        rule.waitUntilAtLeastOneExists(hasText("π = 3.142    1/3 = 0.3333"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/08_settings.png")
        rule.onNode(hasContentDescription("Back")).performClick()

        // Same as units -d 4 -v '3 ft' cm
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.01094) cm"), 10_000)
        rule.onNode(hasText("91.44 cm")).assertExists()
        assertEquals(4, AppSettings(rule.activity).digits)

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasContentDescription("Significant digits")).performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        rule.waitUntilAtLeastOneExists(hasText("15 (max)"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.0109361329833771) cm"), 10_000)
        assertEquals(15, AppSettings(rule.activity).digits)
    }

    @Test
    fun resultStyleSettingChangesResultsAndCopy() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 ft")
        wantField().performTextInput("cm")
        rule.waitUntilAtLeastOneExists(hasText("(1 / 0.010936133) cm"), 10_000)

        // Full without the reciprocal line (units -1 -v).
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Show reciprocal line")).performScrollTo().performClick()
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("(1 / 0.010936133) cm")).fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasText("91.44 cm")).assertExists()

        // Number only (units -t): just the number, and copy gives just the number.
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Number only")).performScrollTo().performClick()
        rule.onRoot().captureRoboImage("screenshots/09_result_style.png")
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("91.44"), 10_000)
        rule.onNode(hasContentDescription("Copy")).performClick()
        val clip = rule.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
        assertEquals("91.44", clip.getItemAt(0).text.toString())

        // Terse mode is strict: no reciprocal conversions, as with units -t.
        haveField().performTextReplacement("Hz")
        wantField().performTextReplacement("s")
        rule.waitUntilAtLeastOneExists(hasText("Conformability error: 1 / s vs s"), 10_000)

        val saved = AppSettings(rule.activity)
        assertEquals(ResultStyle.NUMBER_ONLY, saved.resultStyle)
        assertEquals(false, saved.showReciprocal)
    }

    @Test
    fun unitSystemSettingReloadsTheDatabase() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("statcoulomb")
        rule.waitUntilAtLeastOneExists(hasText("definition"), 10_000)
        rule.onNode(hasText("Gaussian units")).assertDoesNotExist()

        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("International System of Units (default)")).assertExists() // description of the selection
        rule.onNode(hasText("Unit system") and hasText("SI")).performClick() // opens the dropdown
        rule.waitUntilAtLeastOneExists(hasText("Gaussian") and hasClickAction(), 10_000)
        rule.onNode(hasText("CGS-Gaussian", substring = true)).assertDoesNotExist() // menu rows show names only
        rule.onRoot().captureRoboImage("screenshots/13_unit_system_menu.png")
        rule.onNode(hasText("Gaussian") and hasClickAction()).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Unit system") and hasText("Gaussian"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()

        // Same as units -u gaussian statcoulomb
        rule.waitUntilAtLeastOneExists(hasText("1 sqrt_cm^3 sqrt_g / s"), 10_000)
        rule.onNode(hasText("Gaussian units")).assertExists()
        // On its own line above "You have", not squeezed in next to "Compatible units".
        val banner = rule.onNode(hasText("Gaussian units")).fetchSemanticsNode().boundsInRoot
        val have = haveField().fetchSemanticsNode().boundsInRoot
        assertTrue(banner.bottom <= have.top)
        // The banner shows just the system's name.
        rule.onNode(hasText("CGS-Gaussian", substring = true)).assertDoesNotExist()
        rule.onRoot().captureRoboImage("screenshots/10_gaussian.png")
        assertEquals(UnitSystem.GAUSSIAN, AppSettings(rule.activity).unitSystem)

        // The chip opens Settings; back to SI.
        rule.onNode(hasText("Gaussian units")).performClick()
        rule.onNode(hasText("Unit system") and hasText("Gaussian")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("SI") and hasClickAction() and !hasText("Unit system"), 10_000)
        rule.onNode(hasText("SI") and hasClickAction() and !hasText("Unit system")).performClick()
        rule.waitUntilAtLeastOneExists(hasText("Unit system") and hasText("SI"), 10_000)
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitUntilAtLeastOneExists(hasText("3.335641e-10 A s"), 10_000)
        rule.onNode(hasText("Gaussian units")).assertDoesNotExist()
    }

    @Test
    fun onlineDataUpdatesFromSettings() {
        val rates = """{"result":"success","time_last_update_unix":1766448001,"time_next_update_unix":4102444800,
               "base_code":"USD","rates":{"USD":1,"AED":4,"EUR":0.85,"GBP":0.75}}"""
        val spot = "https://services.packetizer.com/spotprices/?f=json"
        val btc = "https://services.packetizer.com/btc/?f=json"
        try {
            CpiRepository.post = { _, _ -> throw java.io.IOException("offline") }
            rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
            haveField().performTextInput("10 US$")
            wantField().performTextInput("uaedirham")
            rule.waitUntilAtLeastOneExists(hasText("36.725 uaedirham"), 10_000)

            rule.onNode(hasContentDescription("Settings")).performClick()
            rule.onNode(hasText("Online data")).performScrollTo()
            // The bundled data, each item with its date.
            rule.onNode(hasText("Currency exchange rates")).assertExists()
            rule.onNode(hasText("From exchangerate-api.com (USD base), Feb 18, 2024")).assertExists()
            rule.onNode(hasText("Commodity prices")).assertExists()
            rule.onNode(hasText("Bitcoin, gold, silver and platinum, Feb 18, 2024")).assertExists()
            rule.onNode(hasText("Inflation")).assertExists()
            rule.onNode(hasText("US consumer price index, Feb 18, 2024, through January 2024")).assertExists()

            // Offline: everything fails on its own line, and the bundled data stays.
            CurrencyRepository.fetch = { throw java.io.IOException("offline") }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Could not update: offline. Using the data above.")).fetchSemanticsNodes().size == 3 }

            // Rates fail, prices succeed: with no saved rates, prices can't be written yet.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    spot -> """{"gold":"2650.40","silver":"30.12","platinum":"1001.50"}"""
                    btc -> """{"usd":"98765.43"}"""
                    else -> throw java.io.IOException("HTTP 503")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Could not update: HTTP 503. Using the data above."), 10_000)
            rule.onNode(hasText("needs the exchange rates to be downloaded once", substring = true)).assertExists()

            // Everything works.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    "https://open.er-api.com/v6/latest/USD" -> rates
                    spot -> """{"date":"2025-12-22","gold":"2650.40","silver":"30.12","platinum":"1001.50"}"""
                    btc -> """{"usd":"98765.43"}"""
                    else -> error("unexpected $url")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("Updated.")).fetchSemanticsNodes().size == 2 }
            rule.waitUntilAtLeastOneExists(hasText("From exchangerate-api.com (USD base), Dec 23, 2025"), 10_000)
            val today = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).format(java.time.LocalDate.now())
            rule.onNode(hasText("Bitcoin, gold, silver and platinum, $today")).assertExists()
            rule.onNode(hasText("Update all")).performScrollTo()
            rule.onRoot().captureRoboImage("screenshots/11_currency.png")

            // The rates server's next update is in the future: rates aren't downloaded again,
            // prices are. Bitcoin failing keeps its previous price.
            CurrencyRepository.fetch = { url ->
                when (url) {
                    spot -> """{"gold":"2700","silver":"31","platinum":"1010"}"""
                    btc -> throw java.io.IOException("HTTP 404")
                    else -> error("should not download $url")
                }
            }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Already the latest. The server updates once a day", substring = true), 10_000)
            rule.onNode(hasText("Partly updated (HTTP 404); the rest kept their previous prices.")).assertExists()

            rule.activity.onBackPressedDispatcher.onBackPressed()
            rule.waitUntilAtLeastOneExists(hasText("40 uaedirham"), 10_000)
            // Gold from the last update, bitcoin from the one before.
            haveField().performTextReplacement("1 troyounce goldprice")
            wantField().performTextReplacement("US$")
            rule.waitUntilAtLeastOneExists(hasText("2700 US$", substring = true), 10_000)
            haveField().performTextReplacement("1 bitcoin")
            rule.waitUntilAtLeastOneExists(hasText("98765.43 US$", substring = true), 10_000)
        } finally {
            CurrencyRepository.fetch = { error("no network in tests") }
            CpiRepository.post = { _, _ -> error("no network in tests") }
        }
    }

    @Test
    fun consumerPriceIndexUpdatesFromSettings() {
        val thisYear = java.time.LocalDate.now().year
        val requests = mutableListOf<String>()
        try {
            CurrencyRepository.fetch = { throw java.io.IOException("offline") }
            // A made-up index: one January value per year, rising 3 a year from 10 in 1913.
            CpiRepository.post = { url, body ->
                assertEquals("https://api.bls.gov/publicAPI/v2/timeseries/data/", url)
                requests += body
                val start = Regex(""""startyear": "(\d+)"""").find(body)!!.groupValues[1].toInt()
                val end = Regex(""""endyear": "(\d+)"""").find(body)!!.groupValues[1].toInt()
                val data = (end downTo start).joinToString(",") { y ->
                    """{"year":"$y","period":"M01","periodName":"January","value":"${10 + 3 * (y - 1913)}.5","footnotes":[{}]}"""
                }
                """{"status":"REQUEST_SUCCEEDED","responseTime":50,"message":[],"Results":{"series":[{"seriesID":"CUUR0000SA0","data":[$data]}]}}"""
            }
            rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
            rule.onNode(hasContentDescription("Settings")).performClick()
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Updated."), 10_000)
            rule.waitUntilAtLeastOneExists(hasText("through January $thisYear", substring = true), 10_000)
            assertEquals(CpiUpdater.windows(thisYear).size, requests.size)

            // Pressed again: BLS publishes monthly, so no new download.
            CpiRepository.post = { _, _ -> error("should not download again") }
            rule.onNode(hasText("Update all")).performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("The BLS publishes monthly", substring = true), 10_000)

            rule.activity.onBackPressedDispatcher.onBackPressed()
            haveField().performTextInput("USinflation_since(1913+1/12)")
            // January this year over January 1913: (10 + 3 (thisYear - 1913) + 0.5) / 10.5
            val expected = (10 + 3 * (thisYear - 1913) + 0.5) / 10.5
            rule.waitUntilAtLeastOneExists(hasText(String.format(java.util.Locale.ROOT, "%.8g", expected).trimEnd('0').trimEnd('.'), substring = true), 10_000)
        } finally {
            CurrencyRepository.fetch = { error("no network in tests") }
            CpiRepository.post = { _, _ -> error("no network in tests") }
        }
    }

    @Test
    fun suggestsNamesWhileTypingAndReplacesOnlyTheWord() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        haveField().performTextInput("3 fortn")
        rule.waitUntilAtLeastOneExists(hasText("fortnight") and hasText("14 day"), 10_000)
        rule.onRoot().captureRoboImage("screenshots/12_suggestions.png")
        rule.onNode(hasText("fortnight") and hasText("14 day")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("3 fortnight"), 10_000)
        rule.onNode(hasText("14 day")).assertDoesNotExist() // the menu closes: nothing more to complete

        // Prefixes and functions are suggested too, with their kind.
        wantField().performTextInput("kil")
        rule.waitUntilAtLeastOneExists(hasText("kilo-") and hasText("prefix"), 10_000)
        rule.onNode(hasText("kilo-") and hasText("prefix")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("kilo"), 10_000)
        wantField().performTextInput("sec")
        rule.waitUntilAtLeastOneExists(hasText("kilosecond"), 10_000)
        rule.onNode(hasText("kilosecond")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("kilosecond"), 10_000)
        rule.waitUntilAtLeastOneExists(hasText("3628.8 kilosecond"), 10_000)
    }

    @Test
    fun suggestionsCloseAfterAPickAndWorkInsideExpressions() {
        rule.waitUntilAtLeastOneExists(hasText("nonlinear units", substring = true), 10_000)
        // "foot" is a prefix of other names (footcandle, ...): the menu must still close on a pick.
        haveField().performTextInput("3 foo")
        rule.waitUntilAtLeastOneExists(hasText("foot") and hasText("12 inch"), 10_000)
        rule.onNode(hasText("foot") and hasText("12 inch")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("3 foot"), 10_000)
        rule.waitForIdle()
        rule.onNode(hasText("12 inch")).assertDoesNotExist()

        // A number written against a unit: "2lbf" completes "lbf".
        wantField().performTextInput("2lb")
        rule.waitUntilAtLeastOneExists(hasText("lbf") and hasText("lb force"), 10_000)
        rule.onNode(hasText("lbf") and hasText("lb force")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("2lbf"), 10_000)
        // ... and after an operator.
        wantField().performTextInput("*f")
        rule.waitUntilAtLeastOneExists(hasText("ft") and hasText("foot"), 10_000)
        rule.onNode(hasText("ft") and hasText("foot")).performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("2lbf*ft"), 10_000)
    }
}
