package dev.muni.tclremote

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager

/**
 * The TV identifies this phone by a self-signed client certificate. It is created once,
 * kept in app-private storage, and reused so the TV only asks for a pairing code once.
 */
class CertManager(context: Context) {
    private val prefs = context.getSharedPreferences("client_cert", Context.MODE_PRIVATE)

    val certificate: X509Certificate
    private val privateKey: PrivateKey

    init {
        val keyB64 = prefs.getString("key", null)
        val certB64 = prefs.getString("cert", null)
        if (keyB64 != null && certB64 != null) {
            privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(Base64.decode(keyB64, Base64.NO_WRAP)))
            certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(Base64.decode(certB64, Base64.NO_WRAP))) as X509Certificate
        } else {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048)
            val kp = kpg.generateKeyPair()
            val now = System.currentTimeMillis()
            val day = 86_400_000L
            val name = X500Name("CN=atvremote, O=Phone Remote")
            val builder = JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now), Date(now - day), Date(now + 3650L * day), name, kp.public
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
            certificate = JcaX509CertificateConverter().getCertificate(builder.build(signer))
            privateKey = kp.private
            prefs.edit()
                .putString("key", Base64.encodeToString(privateKey.encoded, Base64.NO_WRAP))
                .putString("cert", Base64.encodeToString(certificate.encoded, Base64.NO_WRAP))
                .apply()
        }
    }

    val sslContext: SSLContext by lazy {
        // This keystore lives only long enough to initialise the TLS key managers.
        val random = SecureRandom()
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        val password = CharArray(32) { "0123456789abcdef"[random.nextInt(16)] }
        try {
            ks.setKeyEntry("client", privateKey, password, arrayOf(certificate))
            kmf.init(ks, password)
        } finally {
            password.fill('\u0000')
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, arrayOf(TvTrustManager(pins)), random)
        ctx
    }

    private val pins = context.getSharedPreferences("tv_pins", Context.MODE_PRIVATE)

    /**
     * Forgets the TV certificates remembered for [host], before pairing with it again.
     * Call off the main thread: a host name is looked up to match the stored address.
     */
    fun forgetTv(host: String) {
        val addr = try { InetAddress.getByName(host).hostAddress } catch (_: Exception) { null }
        val prefixes = setOfNotNull("$host:", addr?.let { "$it:" })
        val e = pins.edit()
        pins.all.keys.filter { k -> prefixes.any { k.startsWith(it) } }.forEach { e.remove(it) }
        e.commit()
    }

    class TvCertificateChangedException(host: String) :
        CertificateException("The TV at $host presented a different certificate than before")

    /**
     * The TV uses its own self-signed certificate on the local network, so there is no CA
     * to check it against. Instead this trusts the certificate the TV shows the first time
     * (when the on-screen pairing code proves it is the right TV), remembers its SHA-256
     * fingerprint per address and port, and refuses any other certificate there afterwards.
     */
    private class TvTrustManager(private val pins: SharedPreferences) : X509ExtendedTrustManager() {

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
            val s = socket ?: throw CertificateException("No peer address")
            val addr = s.inetAddress?.hostAddress ?: throw CertificateException("No peer address")
            verify(chain, "$addr:${s.port}", addr)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
            val e = engine ?: throw CertificateException("No peer address")
            val host = e.peerHost ?: throw CertificateException("No peer address")
            verify(chain, "$host:${e.peerPort}", host)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            throw CertificateException("Server identity is required to check the TV certificate")
        }

        private fun verify(chain: Array<out X509Certificate>?, key: String, host: String) {
            if (chain.isNullOrEmpty()) throw CertificateException("The TV sent no certificate")
            val fp = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
                .joinToString("") { "%02x".format(it) }
            val pinned = pins.getString(key, null)
            when {
                pinned == null -> pins.edit().putString(key, fp).apply()
                pinned != fp -> throw TvCertificateChangedException(host)
            }
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
            throw CertificateException("Client certificates are not accepted")
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
            throw CertificateException("Client certificates are not accepted")
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            throw CertificateException("Client certificates are not accepted")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }
}
