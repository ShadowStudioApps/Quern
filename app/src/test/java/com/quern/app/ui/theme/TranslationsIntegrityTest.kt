package com.quern.app.ui.theme

import com.quern.app.domain.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class TranslationsIntegrityTest {

    private val requiredLocales = listOf("ar", "fr", "es", "de", "tr", "ru", "pt")

    private val placeholderRegex = Regex("""%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfoxXeEgGaAcbBhH%]""")

    private fun resDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/res from ${File(".").absolutePath}")
    }

    private fun parseStringsXml(file: File): LinkedHashMap<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as org.w3c.dom.Element
            if (el.getAttribute("translatable") == "false") continue
            val name = el.getAttribute("name")
            map[name] = el.textContent.orEmpty()
        }
        return map
    }

    private fun extractPlaceholders(value: String): List<String> =
        placeholderRegex.findAll(value)
            .map { it.value }
            .filter { it != "%%" }
            .sorted()
            .toList()

    @Test
    fun allLocalesHaveEveryKeyAndMatchingPlaceholdersWithValidEscaping() {
        val res = resDir()
        val englishFile = File(res, "values/strings.xml")
        assertTrue("English strings.xml must exist", englishFile.isFile)
        val english = parseStringsXml(englishFile)
        assertTrue("English strings.xml must not be empty", english.size > 700)

        for (locale in requiredLocales) {
            val file = File(res, "values-$locale/strings.xml")
            assertTrue("Missing values-$locale/strings.xml", file.isFile)
            val localized = parseStringsXml(file)

            val missing = english.keys - localized.keys
            assertTrue("values-$locale is missing ${missing.size} keys: ${missing.take(10)}", missing.isEmpty())

            val extra = localized.keys - english.keys
            assertTrue("values-$locale has ${extra.size} extra keys: ${extra.take(10)}", extra.isEmpty())

            val orderMismatch = english.keys.toList() != localized.keys.toList()
            assertFalse("values-$locale key order differs from values/strings.xml", orderMismatch)

            val placeholderErrors = mutableListOf<String>()
            val unescapedApostrophes = mutableListOf<String>()
            for ((key, enVal) in english) {
                val locVal = localized[key].orEmpty()
                val enPh = extractPlaceholders(enVal)
                val locPh = extractPlaceholders(locVal)
                if (enPh != locPh) {
                    placeholderErrors += "$key: expected $enPh got $locPh"
                }
                // Check for unescaped ASCII apostrophe outside double-quoted string values
                val trimmed = locVal.trim()
                if (!(trimmed.startsWith("\"") && trimmed.endsWith("\""))) {
                    var idx = 0
                    while (idx < locVal.length) {
                        if (locVal[idx] == '\'' && (idx == 0 || locVal[idx - 1] != '\\')) {
                            unescapedApostrophes += key
                            break
                        }
                        idx++
                    }
                }
            }
            assertTrue(
                "values-$locale placeholder mismatches: ${placeholderErrors.take(10)}",
                placeholderErrors.isEmpty()
            )
            assertTrue(
                "values-$locale has unescaped apostrophes in keys: ${unescapedApostrophes.take(10)}",
                unescapedApostrophes.isEmpty()
            )
        }
    }

    @Test
    fun kotlinStringTablesAreCompleteForAllSupportedLanguages() {
        val nonEnglish = listOf(
            AppLanguage.ARABIC,
            AppLanguage.FRENCH,
            AppLanguage.SPANISH,
            AppLanguage.GERMAN,
            AppLanguage.TURKISH,
            AppLanguage.RUSSIAN,
            AppLanguage.PORTUGUESE
        )
        for (lang in nonEnglish) {
            val s = stringsFor(lang)
            assertFalse("$lang navHome must be translated", s.navHome == EnglishStrings.navHome)
            assertFalse("$lang switchProfileSubtitle must be translated", s.switchProfileSubtitle == EnglishStrings.switchProfileSubtitle)
            assertFalse("$lang posterSizeLabel must be translated", s.posterSizeLabel == EnglishStrings.posterSizeLabel)
            assertFalse("$lang posterShapeLabel must be translated", s.posterShapeLabel == EnglishStrings.posterShapeLabel)
            assertFalse("$lang posterCornerLabel must be translated", s.posterCornerLabel == EnglishStrings.posterCornerLabel)
            assertFalse("$lang manageProfilesLabel must be translated", s.manageProfilesLabel == EnglishStrings.manageProfilesLabel)
            assertFalse("$lang addProfileLabel must be translated", s.addProfileLabel == EnglishStrings.addProfileLabel)
        }
        assertEquals(EnglishStrings, stringsFor(AppLanguage.ENGLISH))
    }
}
