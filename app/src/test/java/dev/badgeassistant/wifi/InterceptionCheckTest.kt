package dev.badgeassistant.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterceptionCheckTest {
    @Test fun trustedHandshakeIsClean() {
        assertEquals(Interception.Clean, InterceptionCheck.verdict(Handshake.TRUSTED, captivePortal = false))
    }

    // Review 2026-12-02: Android marks an intercepting network "not validated" (partial connectivity) because its
    // own HTTPS probe fails too, so "not validated" must not mean "sign-in page".
    @Test fun rejectedCertificateWithoutSignInPageIsIntercepted() {
        assertEquals(Interception.Intercepted, InterceptionCheck.verdict(Handshake.CERT_REJECTED, captivePortal = false))
    }

    @Test fun signInPageIsCaptivePortal() {
        assertEquals(Interception.CaptivePortal, InterceptionCheck.verdict(Handshake.CERT_REJECTED, captivePortal = true))
        assertEquals(Interception.CaptivePortal, InterceptionCheck.verdict(Handshake.NET_ERROR, captivePortal = true))
    }

    @Test fun networkErrorIsUnknown() {
        assertTrue(InterceptionCheck.verdict(Handshake.NET_ERROR, captivePortal = false) is Interception.Unknown)
    }
}
