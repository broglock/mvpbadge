package dev.badgeassistant.card

/** The owner's details for the badge QR card (Settings → My card). No phone number, by design. */
data class Card(
    val name: String = "",
    val title: String = "",
    val company: String = "",
    val email: String = "",
    val linkedIn: String = "",
)

/** What the two badge codes contain. */
object CardContent {
    private val PROFILE = Regex("""^(?:https?://)?(?:[a-z]{2,3}\.)?linkedin\.com/(in|company)/([^/?#\s]+)""", RegexOption.IGNORE_CASE)

    /** The LinkedIn link as typed or pasted, cleaned to `https://www.linkedin.com/in/<id>`; null if it isn't one. */
    fun linkedInUrl(raw: String): String? {
        val m = PROFILE.find(raw.trim()) ?: return null
        return "https://www.linkedin.com/${m.groupValues[1].lowercase()}/${m.groupValues[2]}"
    }

    /** A vCard 3.0 with only the fields filled in; null when there's neither a name nor an email. */
    fun vcard(c: Card): String? {
        if (c.name.isBlank() && c.email.isBlank()) return null
        val lines = buildList {
            add("BEGIN:VCARD")
            add("VERSION:3.0")
            val name = c.name.trim().ifBlank { c.email.trim() }
            add("N:" + nField(name))
            add("FN:" + esc(name))
            if (c.title.isNotBlank()) add("TITLE:" + esc(c.title.trim()))
            if (c.company.isNotBlank()) add("ORG:" + esc(c.company.trim()))
            if (c.email.isNotBlank()) add("EMAIL:" + esc(c.email.trim()))
            linkedInUrl(c.linkedIn)?.let { add("URL:$it") }
            add("END:VCARD")
        }
        return lines.joinToString("\r\n")
    }

    /** "Jo Doe" → "Doe;Jo;;;" (family;given). */
    private fun nField(name: String): String {
        val parts = name.split(Regex("""\s+"""))
        return if (parts.size < 2) "${esc(name)};;;;" else "${esc(parts.last())};${esc(parts.dropLast(1).joinToString(" "))};;;"
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")
}
