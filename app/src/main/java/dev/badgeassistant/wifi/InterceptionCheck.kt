package dev.badgeassistant.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.badgeassistant.android.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.security.cert.CertificateException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** How the TLS handshake with the test site went. */
enum class Handshake { TRUSTED, CERT_REJECTED, NET_ERROR }

/**
 * Is someone intercepting secure web traffic on this Wi-Fi? The phone opens one HTTPS connection to a
 * well-known site and lets Android check the certificate: an intercepting proxy can't show a publicly
 * trusted certificate for it, and this app doesn't trust user-installed certificates. Nothing about the
 * owner is sent; no page body is read.
 */
object InterceptionCheck {
    const val HOST = "https://www.google.com/generate_204"

    /**
     * Only a network Android flags as a sign-in page counts as one. "Not validated" is not enough: Android's own
     * HTTPS probe fails on an intercepting network too and marks it partial connectivity (review 2026-12-02).
     */
    fun verdict(handshake: Handshake, captivePortal: Boolean): Interception = when {
        captivePortal -> Interception.CaptivePortal
        handshake == Handshake.TRUSTED -> Interception.Clean
        handshake == Handshake.CERT_REJECTED -> Interception.Intercepted
        else -> Interception.Unknown("no connection")
    }

    suspend fun run(context: Context): Interception = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        // The Wi-Fi network itself: Android may route other traffic over mobile data when Wi-Fi looks broken.
        @Suppress("DEPRECATION")
        val net = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            ?: return@withContext Interception.Unknown("not on Wi-Fi")
        val caps = cm.getNetworkCapabilities(net) ?: return@withContext Interception.Unknown("not on Wi-Fi")
        val captive = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val handshake = try {
            val conn = net.openConnection(URL(HOST)) as HttpsURLConnection
            conn.connectTimeout = TIMEOUT_MS; conn.readTimeout = TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.connect() // the handshake, with Android's own certificate checks
            conn.disconnect()
            Handshake.TRUSTED
        } catch (e: SSLHandshakeException) {
            L.w("wifi: certificate rejected", e); Handshake.CERT_REJECTED
        } catch (e: SSLPeerUnverifiedException) {
            L.w("wifi: certificate rejected", e); Handshake.CERT_REJECTED
        } catch (e: java.io.IOException) {
            if (e.cause is CertificateException) Handshake.CERT_REJECTED else { L.w("wifi: interception check failed", e); Handshake.NET_ERROR }
        }
        verdict(handshake, captive).also { L.i("wifi: interception check $handshake captivePortal=$captive -> $it") }
    }

    private const val TIMEOUT_MS = 8_000
}
