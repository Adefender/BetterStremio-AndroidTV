package io.betterstremio.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    private fun choose(file: List<String>, addons: List<String>, loading: Boolean = false, languages: List<String?> = listOf(null, "eng", "hun")) =
        chooseSubtitle(languages, loading, { l -> file.firstOrNull { sameLanguage(it, l) } }, { l -> addons.firstOrNull { sameLanguage(it, l) } })

    @Test fun firstLanguageInTheFile() = assertEquals(SubtitleChoice("en", null), choose(listOf("hu", "en"), listOf("eng")))
    @Test fun firstLanguageFromAnAddonBeatsTheSecondInTheFile() = assertEquals(SubtitleChoice(null, "eng"), choose(listOf("hu"), listOf("eng")))
    @Test fun secondLanguage() {
        assertEquals(SubtitleChoice("hu", null), choose(listOf("de", "hu"), listOf("hun")))
        assertEquals(SubtitleChoice(null, "hun"), choose(listOf("de"), listOf("ger", "hun")))
    }
    @Test fun waitsForAddonsBeforeTheSecond() {
        assertNull(choose(listOf("hu"), emptyList(), loading = true))
        assertEquals(SubtitleChoice("en", null), choose(listOf("en"), emptyList(), loading = true))
    }
    @Test fun nothingFits() {
        assertNull(choose(listOf("de"), listOf("ger")))
        assertNull(choose(listOf("en"), listOf("eng"), languages = listOf(null, null, "")))
    }
    @Test fun languageCodes() {
        assertTrue(sameLanguage("ger", "de") && sameLanguage("fre", "fr-FR") && sameLanguage("jpn", "ja") && sameLanguage("hun", "hu"))
        assertFalse(sameLanguage("eng", "ger") || sameLanguage(null, null))
    }
}
