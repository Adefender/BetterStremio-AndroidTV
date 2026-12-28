package io.betterstremio.tv.core

/** Compares language codes of any form: "en", "eng", "en-US". */
fun sameLanguage(a: String?, b: String?): Boolean {
    fun iso3(code: String?): String? {
        val language = code?.lowercase()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.isNotBlank() } ?: return null
        // The older three-letter codes some files use.
        val old = mapOf("ger" to "deu", "fre" to "fra", "cze" to "ces", "dut" to "nld", "chi" to "zho", "gre" to "ell", "rum" to "ron", "per" to "fas", "slo" to "slk", "ice" to "isl", "alb" to "sqi", "may" to "msa", "pob" to "por")
        return old[language] ?: runCatching { java.util.Locale.forLanguageTag(language).isO3Language }.getOrNull()?.takeIf { it.isNotBlank() } ?: language
    }
    val first = iso3(a) ?: return false
    return first == iso3(b)
}

/** What [chooseSubtitle] found: a track of the file, or an add-on's subtitle. */
data class SubtitleChoice<out E, out X>(val embedded: E?, val external: X?)

/**
 * The best subtitle for [languages], in order of preference. A language counts more than where the subtitle comes from,
 * as in the web app: the file's own track first, then an add-on's, and only then the next language.
 * Null while [loading] add-ons may still have a better one, or when there is nothing.
 */
fun <E : Any, X : Any> chooseSubtitle(languages: List<String?>, loading: Boolean, embedded: (String) -> E?, external: (String) -> X?): SubtitleChoice<E, X>? {
    for (language in languages) {
        if (language.isNullOrBlank()) continue
        embedded(language)?.let { return SubtitleChoice(it, null) }
        external(language)?.let { return SubtitleChoice(null, it) }
        if (loading) return null
    }
    return null
}
