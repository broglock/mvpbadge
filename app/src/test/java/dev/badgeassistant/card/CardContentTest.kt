package dev.badgeassistant.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardContentTest {
    private val full = Card("Jo Doe", "Security Architect", "Contoso", "jo@contoso.com", "linkedin.com/in/jdoe")

    @Test fun normalisesLinkedInUrls() {
        val want = "https://www.linkedin.com/in/jdoe"
        assertEquals(want, CardContent.linkedInUrl("linkedin.com/in/jdoe"))
        assertEquals(want, CardContent.linkedInUrl(" https://www.linkedin.com/in/jdoe/?utm_source=x "))
        assertEquals(want, CardContent.linkedInUrl("www.linkedin.com/in/jdoe"))
        assertEquals(want, CardContent.linkedInUrl("http://linkedin.com/in/jdoe#about"))
        assertNull(CardContent.linkedInUrl(""))
        assertNull(CardContent.linkedInUrl("not a url"))
    }

    @Test fun vcardHasNoPhone() {
        val v = CardContent.vcard(full)!!
        listOf("BEGIN:VCARD", "VERSION:3.0", "FN:Jo Doe", "TITLE:Security Architect", "ORG:Contoso",
            "EMAIL:jo@contoso.com", "URL:https://www.linkedin.com/in/jdoe", "END:VCARD").forEach { assertTrue(it, v.contains(it)) }
        assertFalse(v.contains("TEL"))
    }

    @Test fun vcardOnlyFilledFields() {
        val v = CardContent.vcard(Card(name = "Jo Doe", email = "jo@contoso.com"))!!
        assertFalse(v.contains("TITLE")); assertFalse(v.contains("ORG")); assertFalse(v.contains("URL"))
        assertNull(CardContent.vcard(Card(title = "Only a title")))
    }

    @Test fun escapesVcardText() {
        assertTrue(CardContent.vcard(full.copy(company = "Smith, Jones; Co"))!!.contains("""ORG:Smith\, Jones\; Co"""))
    }
}
