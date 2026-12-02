package dev.badgeassistant.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterceptionCheckTest {
    @Test fun trustedHandshakeIsClean() {
        assertEquals(Interception.Clean, InterceptionCheck.verdict(Handshake.TRUSTED, validated = true))
    }

    @Test fun rejectedCertificateOnAnOnlineNetworkIsIntercepted() {
        assertEquals(Interception.Intercepted, InterceptionCheck.verdict(Handshake.CERT_REJECTED, validated = true))
    }

    @Test fun unvalidatedNetworkIsCaptivePortal() {
        // Before signing in, a portal answers everything itself: that's not an attack.
        assertEquals(Interception.CaptivePortal, InterceptionCheck.verdict(Handshake.CERT_REJECTED, validated = false))
        assertEquals(Interception.CaptivePortal, InterceptionCheck.verdict(Handshake.NET_ERROR, validated = false))
    }

    @Test fun networkErrorIsUnknown() {
        assertTrue(InterceptionCheck.verdict(Handshake.NET_ERROR, validated = true) is Interception.Unknown)
    }
}
