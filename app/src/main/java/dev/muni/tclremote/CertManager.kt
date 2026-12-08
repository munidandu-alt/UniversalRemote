package dev.muni.tclremote

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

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
            val name = X500Name("CN=atvremote, O=TCL Remote")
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
        val password = "tclremote".toCharArray()
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        ks.setKeyEntry("client", privateKey, password, arrayOf(certificate))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, password)
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, arrayOf(AcceptTvCertificate), SecureRandom())
        ctx
    }

    /**
     * The TV uses its own self-signed certificate on the local network, so there is no CA
     * to check it against. Pairing (the code on screen) is what establishes trust.
     */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object AcceptTvCertificate : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }
}
