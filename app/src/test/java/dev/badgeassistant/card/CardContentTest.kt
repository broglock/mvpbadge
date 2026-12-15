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

    // Review 2026-12-02: the code's corners must sit inside the badge's round screen (360 of 368 px).
    @Test fun qrFitsInsideTheCircle() {
        for (modules in listOf(29, 33, 49, 57)) {
            val r = QrLayout.square(368, 368, modules)
            val cx = 184f; val cy = 184f
            for ((x, y) in listOf(r.left to r.top, r.right to r.top, r.left to r.bottom, r.right to r.bottom)) {
                val d = kotlin.math.hypot(x - cx, y - cy)
                assertTrue("modules=$modules corner ($x,$y) at $d", d <= 176f)
            }
        }
    }
}
