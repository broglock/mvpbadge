package dev.badgeassistant.memory

/** Name matching that survives speech recognition spellings ("Jon" for "John", "Sean" for "Shawn"). */
object NameMatch {
    /** Compares first names: equal, one edit apart (4+ letters), or the same rough sound. */
    fun same(a: String, b: String): Boolean {
        val x = first(a)
        val y = first(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (x.length >= 4 && y.length >= 4 && edits(x, y) <= 1) return true
        return key(x) == key(y)
    }

    /** Stored people whose name matches [name], most recently met first. */
    fun candidates(name: String, people: List<Person>): List<Person> =
        people.filter { same(it.name, name) }.sortedByDescending { it.lastMetMs }

    private fun first(s: String) = s.trim().split(Regex("\\s+")).firstOrNull().orEmpty().lowercase().filter { it in 'a'..'z' }

    /** First letter, then the consonants without 'h' and 'w', doubles collapsed. */
    private fun key(s: String): String {
        val rest = s.drop(1).filter { it !in "aeiouyhw" }
        val sb = StringBuilder().append(s[0])
        for (c in rest) if (sb.last() != c) sb.append(c)
        return sb.toString()
    }

    private fun edits(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val cur = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
        }
        return d[b.length]
    }
}
