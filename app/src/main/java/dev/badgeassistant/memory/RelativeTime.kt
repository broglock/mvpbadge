package dev.badgeassistant.memory

/** Time since something, the way the badge says it: "a few hours", "about four months". */
object RelativeTime {
    private val NUMBERS = listOf("", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven")

    /** "a few hours ago", but "just now" and "yesterday" without the "ago". */
    fun ago(nowMs: Long, thenMs: Long): String = spoken(nowMs, thenMs).let { if (it == "just now" || it == "yesterday") it else "$it ago" }

    fun spoken(nowMs: Long, thenMs: Long): String {
        val min = (nowMs - thenMs).coerceAtLeast(0) / 60_000
        val hours = min / 60
        val days = hours / 24
        return when {
            min < 1 -> "just now"
            min < 45 -> "a few minutes"
            min < 90 -> "about an hour"
            hours < 20 -> "a few hours"
            hours < 48 -> "yesterday"
            days < 10 -> "a few days"
            days < 21 -> "about two weeks"
            days < 45 -> "about a month"
            days < 330 -> "about ${NUMBERS[(days / 30).toInt().coerceIn(2, 11)]} months"
            days < 730 -> "over a year"
            else -> "a couple of years or more"
        }
    }
}
