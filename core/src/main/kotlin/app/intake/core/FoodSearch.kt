package app.intake.core

/**
 * Ranks catalogue items for a search box. Matches the name and every alias, so "bhindi",
 * "okra" and "lady finger" all find the same dish. Higher scores rank first; 0 means no match.
 */
object FoodSearch {
    fun score(query: String, name: String, aliases: List<String> = emptyList()): Int {
        val q = normalize(query)
        if (q.isEmpty()) return 0
        return (listOf(name) + aliases).maxOf { scoreOne(q, normalize(it)) }
    }

    fun <T> rank(query: String, items: List<T>, name: (T) -> String, aliases: (T) -> List<String>): List<T> =
        items.map { it to score(query, name(it), aliases(it)) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<T, Int>> { it.second }.thenBy { name(it.first).length })
            .map { it.first }

    private fun scoreOne(q: String, text: String): Int {
        if (text.isEmpty()) return 0
        val words = text.split(' ')
        val queryWords = q.split(' ')
        return when {
            text == q -> 100
            text.startsWith(q) -> 80
            words.any { it.startsWith(q) } -> 60
            queryWords.all { qw -> words.any { it.startsWith(qw) } } -> 50
            text.contains(q) -> 30
            else -> 0
        }
    }

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
}
