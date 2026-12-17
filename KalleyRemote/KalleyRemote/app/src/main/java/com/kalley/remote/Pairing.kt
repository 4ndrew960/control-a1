package com.kalley.remote

import android.content.Context
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLSocket

/** Emparejamiento con Android TV (puerto 6467). La TV muestra un código de 6 caracteres. */
class Pairing(private val context: Context, private val host: String) {
    private lateinit var sock: SSLSocket

    fun start() {
        sock = Tls.socket(context, host, 6467)
        sock.soTimeout = 20000
        exchange { msg(10) { str(1, "atvremote"); str(2, "Kalley Remote") } }
        exchange { msg(20) { msg(1) { varint(1, 3); varint(2, 6) }; varint(3, 1) } }
        exchange { msg(30) { msg(1) { varint(1, 3); varint(2, 6) }; varint(2, 1) } }
        // En este punto la TV ya muestra el código en pantalla.
    }

    fun finish(code: String) {
        val c = code.trim().uppercase()
        require(c.length == 6 && c.all { it in "0123456789ABCDEF" }) { "Código inválido" }
        val codeBytes = hex(c)
        val server = sock.session.peerCertificates[0] as X509Certificate
        val client = Tls.clientCert(context)
        val md = MessageDigest.getInstance("SHA-256")
        for (k in listOf(client.publicKey as RSAPublicKey, server.publicKey as RSAPublicKey)) {
            md.update(hex(k.modulus.toString(16)))
            md.update(hex(k.publicExponent.toString(16)))
        }
        md.update(codeBytes, 1, 2)
        val hash = md.digest()
        if (hash[0] != codeBytes[0]) throw IllegalStateException("Código incorrecto, revísalo en la TV")
        exchange { msg(40) { bytes(1, hash) } }
        try { sock.close() } catch (_: Exception) {}
    }

    fun cancel() { try { sock.close() } catch (_: Exception) {} }

    private fun hex(s0: String): ByteArray {
        val s = if (s0.length % 2 == 1) "0$s0" else s0
        return ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    private fun exchange(build: PbWriter.() -> Unit) {
        val w = PbWriter().varint(1, 2).varint(2, 200).apply(build)
        Frames.write(sock.outputStream, w.toBytes())
        val r = PbReader(Frames.read(sock.inputStream))
        if (r.ints[2] != 200L) throw IllegalStateException("La TV rechazó el emparejamiento (${r.ints[2]})")
    }
}
