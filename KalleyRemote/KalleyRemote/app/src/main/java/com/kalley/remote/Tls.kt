package com.kalley.remote

import android.content.Context
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

private data class ClientIdentity(val certificate: X509Certificate, val privateKey: PrivateKey)

/** Persistent software RSA identity for Android TV's mutual-TLS pairing protocol. */
object Tls {
    private const val CLIENT_ALIAS = "kalley_remote_client"
    private const val IDENTITY_FILE = "android_tv_remote_identity"
    private const val MAX_IDENTITY_PART_SIZE = 64 * 1024
    private val identityLock = Any()

    fun clientCert(context: Context): X509Certificate = identity(context).certificate

    private fun identity(context: Context): ClientIdentity {
        val baseFile = File(context.applicationContext.filesDir, IDENTITY_FILE)
        val atomicFile = AtomicFile(baseFile)
        synchronized(identityLock) {
            return try {
                readIdentity(atomicFile)
            } catch (_: FileNotFoundException) {
                createIdentity(atomicFile)
            }
        }
    }

    private fun readIdentity(file: AtomicFile): ClientIdentity =
        DataInputStream(file.openRead()).use { input ->
            val certBytes = input.readSizedBytes()
            val keyBytes = input.readSizedBytes()
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
            val privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyBytes))
            ClientIdentity(certificate, privateKey)
        }

    private fun DataInputStream.readSizedBytes(): ByteArray {
        val size = readInt()
        require(size in 1..MAX_IDENTITY_PART_SIZE) { "La identidad TLS guardada está dañada." }
        return ByteArray(size).also(::readFully)
    }

    private fun createIdentity(file: AtomicFile): ClientIdentity {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        val keyPair = generator.generateKeyPair()
        val result = ClientIdentity(createCertificate(keyPair), keyPair.private)
        val output = file.startWrite()
        try {
            val certificateBytes = result.certificate.encoded
            val privateKeyBytes = result.privateKey.encoded
                ?: throw IllegalStateException("No se pudo guardar la clave RSA.")
            DataOutputStream(output).apply {
                writeSizedBytes(certificateBytes)
                writeSizedBytes(privateKeyBytes)
                flush()
            }
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        return result
    }

    private fun DataOutputStream.writeSizedBytes(bytes: ByteArray) {
        require(bytes.size in 1..MAX_IDENTITY_PART_SIZE)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun createCertificate(keyPair: KeyPair): X509Certificate {
        val commonName = derSequence(
            derSet(derSequence(derOid("2.5.4.3"), der(0x0C, "Kalley Remote".toByteArray(StandardCharsets.UTF_8))))
        )
        val signatureAlgorithm = derSequence(
            derOid("1.2.840.113549.1.1.11"),
            der(0x05, byteArrayOf())
        )
        val now = Instant.now()
        val validity = derSequence(
            der(0x17, UTC_TIME.format(now.minusSeconds(86_400)).toByteArray(StandardCharsets.US_ASCII)),
            der(0x17, UTC_TIME.format(now.plusSeconds(10L * 365 * 24 * 60 * 60)).toByteArray(StandardCharsets.US_ASCII))
        )
        val basicConstraints = derSequence(der(0x01, byteArrayOf(0xFF.toByte())))
        val extensions = der(0xA3, derSequence(
            derSequence(derOid("2.5.29.19"), der(0x04, basicConstraints))
        ))
        val serial = BigInteger.valueOf(System.currentTimeMillis()).toByteArray()
        val tbsCertificate = derSequence(
            der(0xA0, der(0x02, byteArrayOf(2))),
            der(0x02, serial),
            signatureAlgorithm,
            commonName,
            validity,
            commonName,
            keyPair.public.encoded,
            extensions
        )
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(tbsCertificate)
        val certificateDer = derSequence(
            tbsCertificate,
            signatureAlgorithm,
            der(0x03, byteArrayOf(0) + signer.sign())
        )
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certificateDer)) as X509Certificate
    }

    private val UTC_TIME = DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'").withZone(ZoneOffset.UTC)

    private fun derSequence(vararg values: ByteArray) = der(0x30, values.concatBytes())
    private fun derSet(value: ByteArray) = der(0x31, value)

    private fun der(tag: Int, content: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(tag)
        if (content.size < 0x80) {
            output.write(content.size)
        } else {
            var remaining = content.size
            val length = ByteArrayOutputStream()
            while (remaining > 0) {
                length.write(remaining and 0xFF)
                remaining = remaining ushr 8
            }
            val encodedLength = length.toByteArray().reversedArray()
            output.write(0x80 or encodedLength.size)
            output.write(encodedLength)
        }
        output.write(content)
        return output.toByteArray()
    }

    private fun derOid(identifier: String): ByteArray {
        val arcs = identifier.split('.').map(String::toLong)
        require(arcs.size >= 2 && arcs[0] in 0..2 && arcs[1] >= 0)
        val content = ByteArrayOutputStream()
        fun writeArc(value: Long) {
            require(value >= 0)
            var current = value
            val encoded = ByteArrayOutputStream()
            encoded.write((current and 0x7F).toInt())
            current = current ushr 7
            while (current > 0) {
                encoded.write(((current and 0x7F) or 0x80).toInt())
                current = current ushr 7
            }
            content.write(encoded.toByteArray().reversedArray())
        }
        writeArc(arcs[0] * 40 + arcs[1])
        arcs.drop(2).forEach(::writeArc)
        return der(0x06, content.toByteArray())
    }

    private fun Array<out ByteArray>.concatBytes(): ByteArray {
        val output = ByteArrayOutputStream()
        forEach { output.write(it, 0, it.size) }
        return output.toByteArray()
    }

    fun socket(context: Context, host: String, port: Int): SSLSocket {
        val clientIdentity = identity(context)
        val keyManager = object : X509KeyManager {
            override fun getClientAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String>? =
                if (keyType?.contains("RSA", ignoreCase = true) == true) arrayOf(CLIENT_ALIAS) else null

            override fun chooseClientAlias(
                keyTypes: Array<out String>?,
                issuers: Array<out java.security.Principal>?,
                socket: java.net.Socket?
            ) = keyTypes?.firstOrNull { it.contains("RSA", ignoreCase = true) }?.let { CLIENT_ALIAS }

            override fun getServerAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String>? = null
            override fun chooseServerAlias(keyType: String?, issuers: Array<out java.security.Principal>?, socket: java.net.Socket?): String? = null
            override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                if (alias == CLIENT_ALIAS) arrayOf(clientIdentity.certificate) else null

            override fun getPrivateKey(alias: String?): PrivateKey? =
                if (alias == CLIENT_ALIAS) clientIdentity.privateKey else null
        }
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        val contextTls = SSLContext.getInstance("TLS")
        contextTls.init(arrayOf(keyManager), arrayOf(trustManager), null)
        val socket = contextTls.socketFactory.createSocket() as SSLSocket
        socket.connect(InetSocketAddress(host, port), 5000)
        socket.startHandshake()
        return socket
    }
}
