package dev.muni.tclremote

import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Android TV Remote v2 pairing (port 6467). After start() the TV shows a 6-character
 * hex code; finish(code) proves we saw it, and the TV then trusts our certificate.
 */
class PairingSession(
    private val host: String,
    private val ssl: SSLContext,
    private val clientCert: X509Certificate,
    private val clientName: String,
) : Closeable {

    class WrongCodeException(message: String) : Exception(message)

    private var socket: SSLSocket? = null

    fun start() {
        val s = ssl.socketFactory.createSocket() as SSLSocket
        socket = s
        s.connect(InetSocketAddress(host, PORT), 5000)
        s.soTimeout = 15_000
        s.startHandshake()

        send(outer().message(10, ProtoWriter().string(1, SERVICE_NAME).string(2, clientName)))
        expect(11)
        send(outer().message(20, ProtoWriter().message(1, encoding()).int(3, ROLE_INPUT)))
        expect(20)
        send(outer().message(30, ProtoWriter().message(1, encoding()).int(2, ROLE_INPUT)))
        expect(31)
        // The code is now showing on the TV.
    }

    fun finish(code: String) {
        val clean = code.trim().uppercase()
        if (!Regex("[0-9A-F]{6}").matches(clean)) {
            throw WrongCodeException("The code is 6 characters using 0-9 and A-F")
        }
        val codeBytes = ByteArray(3) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val s = socket ?: throw IllegalStateException("Pairing not started")

        val serverKey = s.session.peerCertificates[0].publicKey as RSAPublicKey
        val clientKey = clientCert.publicKey as RSAPublicKey
        val md = MessageDigest.getInstance("SHA-256")
        md.update(unsigned(clientKey.modulus))
        md.update(unsigned(clientKey.publicExponent))
        md.update(unsigned(serverKey.modulus))
        md.update(unsigned(serverKey.publicExponent))
        md.update(codeBytes, 1, 2)
        val hash = md.digest()
        // The first byte of the code is a checksum of the rest, so typos are caught here.
        if (hash[0] != codeBytes[0]) throw WrongCodeException("That code doesn't match")

        send(outer().message(40, ProtoWriter().bytes(1, hash)))
        expect(41)
    }

    private fun unsigned(n: BigInteger): ByteArray {
        val b = n.toByteArray()
        var i = 0
        while (i < b.size - 1 && b[i] == 0.toByte()) i++
        return b.copyOfRange(i, b.size)
    }

    private fun encoding() = ProtoWriter().int(1, ENCODING_HEX).int(2, 6)

    private fun outer() = ProtoWriter().int(1, PROTOCOL_VERSION).int(2, STATUS_OK)

    private fun send(w: ProtoWriter) {
        val s = socket ?: throw IOException("Not connected")
        Framing.write(s.outputStream, w.toByteArray())
    }

    private fun expect(field: Int): ProtoMessage {
        val s = socket ?: throw IOException("Not connected")
        val frame = Framing.read(s.inputStream) ?: throw EOFException("TV closed the pairing connection")
        val msg = ProtoMessage(frame)
        val status = msg.int(2)
        if (status != STATUS_OK) {
            throw IOException(if (status == STATUS_BAD_SECRET) "TV rejected the code" else "TV refused pairing ($status)")
        }
        if (!msg.has(field)) throw IOException("Unexpected reply from TV")
        return msg
    }

    override fun close() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }

    companion object {
        const val PORT = 6467
        private const val SERVICE_NAME = "atvremote"
        private const val PROTOCOL_VERSION = 2
        private const val STATUS_OK = 200
        private const val STATUS_BAD_SECRET = 402
        private const val ENCODING_HEX = 3
        private const val ROLE_INPUT = 1
    }
}
