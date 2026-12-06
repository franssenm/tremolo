package app.tremolo.shared

import app.tremolo.shared.i18n.Translations
import app.tremolo.shared.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslatorTest {
    private val translator = Translator(
        mapOf(
            "Save" to "Opslaan",
            "Tremor bad" to "Tremor erg",
            "Logged: {}" to "Vastgelegd: {}",
            "Trial running until {}" to "Proef loopt tot {}",
            "{} of {} blocks done" to "{} van {} blokken klaar",
            "{} had less {}: {}" to "{2} was minder bij {1}: {3}",
            "{} days" to "{} dagen",
            "DBS appointment in {} days" to "DBS-afspraak over {} dagen",
            " (too few)" to " (te weinig)",
            "{} x" to "{} y",
        ),
    )

    @Test
    fun exactTextsAreTranslated() {
        assertEquals("Opslaan", translator.translate("Save"))
    }

    @Test
    fun unknownTextsStayEnglish() {
        assertEquals("Something new", translator.translate("Something new"))
    }

    @Test
    fun valuesAreKeptAndTranslatedWhenKnown() {
        assertEquals("Proef loopt tot 24 nov 19:31", translator.translate("Trial running until 24 nov 19:31"))
        assertEquals("Vastgelegd: Tremor erg", translator.translate("Logged: Tremor bad"))
        assertEquals("2 van 6 blokken klaar", translator.translate("2 of 6 blocks done"))
    }

    @Test
    fun numberedPlaceholdersReorder() {
        assertEquals("tremor was minder bij A: 5%", translator.translate("A had less tremor: 5%"))
    }

    @Test
    fun theMostSpecificTemplateWins() {
        assertEquals("DBS-afspraak over 5 dagen", translator.translate("DBS appointment in 5 days"))
        assertEquals("14 dagen", translator.translate("14 days"))
    }

    @Test
    fun surroundingSpaceAndLinesAreHandled() {
        assertEquals("  Opslaan ", translator.translate("  Save "))
        assertEquals(" (te weinig)", translator.translate(" (too few)"))
        assertEquals("Tremor erg\n21 nov", translator.translate("Tremor bad\n21 nov"))
    }

    @Test
    fun templatesWithAlmostNoFixedTextAreIgnored() {
        assertEquals("5 x", translator.translate("5 x"))
    }

    @Test
    fun packagedDutchDictionaryLoadsAndIsConsistent() {
        val lines = javaClass.getResourceAsStream("/i18n/nl.tsv")!!.bufferedReader(Charsets.UTF_8).readLines()
        val entries = Translations.parse(lines)
        assertTrue("entries: ${entries.size}", entries.size > 400)
        // Every value the app fills in must have a place in the translation.
        entries.forEach { (key, value) ->
            assertEquals("placeholders in: $key", key.split("{}").size, value.split("{}").size)
        }
        assertNotNull(Translations.forLanguage("nl"))
        assertEquals("Opslaan", Translations.forLanguage("nl")!!.translate("Save"))
        assertEquals("Vastgelegd: Tremor erg", Translations.forLanguage("nl")!!.translate("Logged: Tremor bad"))
    }

    @Test
    fun everyOtherDictionaryCoversTheSameTextsAsTheDutchOne() {
        fun entries(language: String) = Translations.parse(
            javaClass.getResourceAsStream("/i18n/$language.tsv")!!.bufferedReader(Charsets.UTF_8).readLines(),
        )
        val dutch = entries("nl").keys
        val numbered = Regex("""\{(\d+)\}""")
        Translations.languages.filter { it != "en" && it != "nl" }.forEach { language ->
            val own = entries(language)
            assertEquals("texts in $language", dutch, own.keys)
            own.forEach { (key, value) ->
                assertTrue("$language, empty translation of: $key", value.isNotBlank())
                val wanted = key.split("{}").size - 1
                val inOrder = value.split("{}").size - 1
                val byNumber = numbered.findAll(value).map { it.groupValues[1].toInt() }.toList()
                // Either every value in the English order, or every one by its number.
                val fits = (inOrder == wanted && byNumber.isEmpty()) ||
                    (inOrder == 0 && byNumber.sorted() == (1..wanted).toList())
                assertTrue("$language, placeholders in: $key", fits)
            }
            val translator = Translations.forLanguage(language)
            assertNotNull(translator)
            assertTrue("$language translates Save", translator!!.translate("Save") != "Save")
        }
    }

    @Test
    fun aNumberWithItsUnitInsideASentenceGetsTheUnitTranslated() {
        val units = Translator(mapOf("{}{} lower" to "{}{} lager", " percentage points" to " procentpunten"))
        assertEquals("4,2 procentpunten lager", units.translate("4,2 percentage points lower"))
        assertEquals("0.3 °/s lager", units.translate("0.3 °/s lower"))
    }

    @Test
    fun numbersAndUnitsKeepTheirOrderInRightToLeftText() {
        fun shown(text: String) = Translator.isolateLeftToRight(text).replace('\u2066', '<').replace('\u2069', '>')
        assertEquals("الصباح <(8–12)>", shown("الصباح (8–12)"))
        assertEquals("<4 d 18 h>", shown("4 d 18 h"))
        assertEquals("<1.1 °/s (1.1–1.2)>", shown("1.1 °/s (1.1–1.2)"))
        assertEquals("تردد الرعاش: <5.2 Hz>.", shown("تردد الرعاش: 5.2 Hz."))
        assertEquals("(القياسات: <87>)", shown("(القياسات: 87)"))
        assertEquals("<Program C> · الجسم <R 2.9 mA>", shown("Program C · الجسم R 2.9 mA"))
        assertEquals("نعم، بقدر ما", shown("نعم، بقدر ما"))
        // The Arabic comma belongs to the sentence, so a date and a time stay two stretches.
        assertEquals("<2026/12/11>، <10:15> ص", shown("2026/12/11، 10:15 ص"))
        // An Arabic date has direction marks between its numbers; each number stays on its own.
        assertEquals("<11>‏/<12>‏/<2026>، <10:15> ص", shown("11‏/12‏/2026، 10:15 ص"))
        // Text that was treated once is left alone.
        assertEquals(Translator.isolateLeftToRight("4 d 18 h"), Translator.isolateLeftToRight(Translator.isolateLeftToRight("4 d 18 h")))
    }
}
