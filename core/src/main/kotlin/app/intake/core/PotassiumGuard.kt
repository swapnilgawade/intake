package app.intake.core

/**
 * Telmisartan (Telma 40) is an ARB, which can raise blood potassium. While any active
 * medicine is marked as potassium-raising, the app must never suggest potassium
 * supplements or low-sodium salt substitutes (most contain potassium chloride).
 * Recommendation code must pass every candidate through [isBlocked].
 */
object PotassiumGuard {
    private val blockedPhrases = listOf(
        "potassium chloride",
        "potassium supplement",
        "potassium citrate",
        "potassium gluconate",
        "low sodium salt",
        "low-sodium salt",
        "lo salt",
        "losalt",
        "salt substitute",
        "lite salt",
        "light salt",
        "kcl",
    )

    fun isBlocked(name: String, aliases: List<String> = emptyList()): Boolean {
        val haystack = (listOf(name) + aliases).map { it.lowercase() }
        return haystack.any { text -> blockedPhrases.any { phrase -> containsWord(text, phrase) } }
    }

    private fun containsWord(text: String, phrase: String): Boolean =
        Regex("(^|[^a-z])" + Regex.escape(phrase) + "($|[^a-z])").containsMatchIn(text)

    fun <T> filter(candidates: List<T>, guardActive: Boolean, name: (T) -> String): List<T> =
        if (!guardActive) candidates else candidates.filterNot { isBlocked(name(it)) }
}
