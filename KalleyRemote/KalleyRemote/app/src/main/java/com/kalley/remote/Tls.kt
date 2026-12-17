package com.kalley.remote

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

/** Certificado de cliente propio (guardado en el Keystore del teléfono) + conexión TLS a la TV. */
object Tls {
    private const val ALIAS = "kalley_remote_key_v3"

    private fun store(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun ensureKey() {
        if (store().containsAlias(ALIAS)) return
        val now = System.currentTimeMillis()
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setKeySize(2048)
            .setDigests(
                KeyProperties.DIGEST_NONE,
                KeyProperties.DIGEST_SHA1,
                KeyProperties.DIGEST_SHA256,
                KeyProperties.DIGEST_SHA384,
                KeyProperties.DIGEST_SHA512
            )
            .setSignaturePaddings(
                KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                KeyProperties.SIGNATURE_PADDING_RSA_PSS
            )
            .setCertificateSubject(X500Principal("CN=Kalley Remote"))
            .setCertificateSerialNumber(BigInteger.valueOf(now))
            .setCertificateNotBefore(Date(now - 86_400_000L))
            .setCertificateNotAfter(Date(now + 3650L * 86_400_000L))
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            .apply { initialize(spec) }
            .generateKeyPair()
    }

    fun clientCert(): X509Certificate {
        ensureKey()
        return store().getCertificate(ALIAS) as X509Certificate
    }

    fun socket(host: String, port: Int): SSLSocket {
        ensureKey()
        val ks = store()
        val km = object : X509KeyManager {
            override fun getClientAliases(k: String?, i: Array<out Principal>?): Array<String>? =
                if (k?.contains("RSA", ignoreCase = true) == true) arrayOf(ALIAS) else null
            override fun chooseClientAlias(k: Array<out String>?, i: Array<out Principal>?, s: Socket?) =
                k?.firstOrNull { it.contains("RSA", ignoreCase = true) }?.let { ALIAS }
            override fun getServerAliases(k: String?, i: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(k: String?, i: Array<out Principal>?, s: Socket?): String? = null
            override fun getCertificateChain(a: String?) = arrayOf(ks.getCertificate(ALIAS) as X509Certificate)
            override fun getPrivateKey(a: String?) = ks.getKey(ALIAS, null) as PrivateKey
        }
        // La TV usa un certificado propio: en red local aceptamos cualquiera.
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(arrayOf(km), arrayOf(tm), null)
        val s = ctx.socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(host, port), 5000)
        s.startHandshake()
        return s
    }
}
