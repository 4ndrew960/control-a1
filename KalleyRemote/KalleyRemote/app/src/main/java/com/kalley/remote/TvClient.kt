package com.kalley.remote

import android.content.Context
import android.view.KeyEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** Conexión de control remoto con Android TV (puerto 6466). */
class TvClient(
    private val host: String,
    private val context: Context,
    private val onClosed: () -> Unit,
    private val onTextFieldChanged: (Boolean) -> Unit
) {
    private var sock: SSLSocket? = null
    private val writer = Executors.newSingleThreadExecutor()
    private val ready = CountDownLatch(1)
    private val voiceLock = Any()
    @Volatile private var ok = false
    @Volatile private var closed = false
    @Volatile private var imeCounter = 0L
    @Volatile private var imeFieldCounter = 0L
    @Volatile private var imeStatusReceived = false
    @Volatile private var imeFieldActive = false
    @Volatile private var voiceSessionId: Long? = null
    private var voiceReady: CountDownLatch? = null
    @Volatile private var supportedFeatures = 0L

    private companion object {
        const val FEATURE_PING = 1L
        const val FEATURE_KEY = 1L shl 1
        const val FEATURE_IME = 1L shl 2
        const val FEATURE_VOICE = 1L shl 3
        const val FEATURE_POWER = 1L shl 5
        const val FEATURE_VOLUME = 1L shl 6
        const val FEATURE_APP_LINK = 1L shl 9
        const val REQUESTED_FEATURES = FEATURE_PING or FEATURE_KEY or FEATURE_IME or
            FEATURE_VOICE or FEATURE_POWER or FEATURE_VOLUME or FEATURE_APP_LINK
        const val VOICE_CHUNK_SIZE = 20 * 1024
    }

    fun connect() {
        val s = Tls.socket(context, host, 6466)
        sock = s
        thread(isDaemon = true) {
            try { loop(s) } catch (_: Exception) {} finally { close() }
        }
        ready.await(8, TimeUnit.SECONDS)
        if (!ok) { close(); throw IllegalStateException("La TV no respondió") }
    }

    private fun loop(s: SSLSocket) {
        val inp = s.inputStream
        while (true) {
            val m = PbReader(Frames.read(inp))
            when {
                m.blobs.containsKey(1) -> {
                    supportedFeatures = PbReader(m.blobs[1]!!).ints[1] ?: REQUESTED_FEATURES
                    send {
                        msg(1) {
                            varint(1, supportedFeatures and REQUESTED_FEATURES)
                            msg(2) {
                                varint(3, 1)
                                str(4, "1")
                                str(5, "atvremote")
                                str(6, "1.0.0")
                            }
                        }
                    }
                }
                m.blobs.containsKey(2) -> {
                    send { msg(2) { varint(1, supportedFeatures) } }
                    ok = true
                    ready.countDown()
                }
                m.blobs.containsKey(8) -> {
                    val v = PbReader(m.blobs[8]!!).ints[1] ?: 0L
                    send { msg(9) { varint(1, v) } }
                }
                m.blobs.containsKey(20) -> {
                    val ime = PbReader(m.blobs[20]!!)
                    ime.blobs[1]?.let { imeCounter = PbReader(it).ints[1] ?: imeCounter }
                    ime.blobs[2]?.let {
                        val fieldCounter = PbReader(it).ints[1]
                        if (fieldCounter != null) {
                            imeStatusReceived = true
                            imeFieldCounter = fieldCounter
                            imeFieldActive = true
                            onTextFieldChanged(true)
                        }
                    }
                }
                m.blobs.containsKey(21) -> {
                    val batch = PbReader(m.blobs[21]!!)
                    imeCounter = batch.ints[1] ?: imeCounter
                    imeFieldCounter = batch.ints[2] ?: imeFieldCounter
                }
                m.blobs.containsKey(22) -> {
                    imeStatusReceived = true
                    val request = PbReader(m.blobs[22]!!)
                    request.blobs[2]?.let {
                        imeFieldCounter = PbReader(it).ints[1] ?: imeFieldCounter
                        imeFieldActive = true
                        onTextFieldChanged(true)
                    }
                }
                m.blobs.containsKey(30) -> {
                    val sessionId = PbReader(m.blobs[30]!!).ints[1] ?: continue
                    synchronized(voiceLock) {
                        voiceSessionId = sessionId
                        voiceReady?.countDown()
                    }
                    send { msg(30) { varint(1, sessionId) } }
                }
            }
        }
    }

    private fun send(build: PbWriter.() -> Unit) {
        val data = PbWriter().apply(build).toBytes()
        try {
            writer.execute {
                try { Frames.write(sock!!.outputStream, data) } catch (_: Exception) { close() }
            }
        } catch (_: Exception) {}
    }

    fun key(code: Int, direction: Int = 3) {
        if (code == KeyEvent.KEYCODE_BACK) {
            imeFieldActive = false
            onTextFieldChanged(false)
        }
        send { msg(10) { varint(1, code.toLong()); varint(2, direction.toLong()) } }
    }

    fun launch(link: String) = send { msg(90) { str(1, link) } }

    fun text(value: String): Boolean {
        if (value.isBlank()) return false
        if ((supportedFeatures and FEATURE_IME) == 0L || !imeStatusReceived || !imeFieldActive) return false
        sendImeText(value)
        return true
    }

    private fun sendImeText(value: String) {
        val length = value.length
        send {
            msg(21) {
                varint(1, imeCounter)
                varint(2, imeFieldCounter)
                msg(3) {
                    varint(1, 1)
                    msg(2) {
                        varint(1, length.toLong())
                        varint(2, length.toLong())
                        str(3, value)
                    }
                }
            }
        }
    }

    fun startVoice(): Boolean {
        if (!ok || closed || (supportedFeatures and FEATURE_VOICE) == 0L) return false
        val latch = CountDownLatch(1)
        synchronized(voiceLock) {
            voiceSessionId = null
            voiceReady = latch
        }
        key(KeyEvent.KEYCODE_SEARCH)
        val received = latch.await(3, TimeUnit.SECONDS)
        synchronized(voiceLock) { voiceReady = null }
        return received && voiceSessionId != null
    }

    fun sendVoiceSamples(samples: ByteArray) {
        val sessionId = voiceSessionId ?: return
        var offset = 0
        while (offset < samples.size) {
            val length = minOf(VOICE_CHUNK_SIZE, samples.size - offset)
            val chunk = ByteArray(maxOf(8 * 1024, length))
            samples.copyInto(chunk, 0, offset, offset + length)
            send { msg(31) { varint(1, sessionId); bytes(2, chunk) } }
            offset += length
        }
    }

    fun endVoice() {
        val sessionId = synchronized(voiceLock) {
            voiceReady?.countDown()
            voiceReady = null
            voiceSessionId.also { voiceSessionId = null }
        } ?: return
        send { msg(32) { varint(1, sessionId) } }
    }

    fun close() {
        if (closed) return
        closed = true
        ready.countDown()
        try { sock?.close() } catch (_: Exception) {}
        writer.shutdown()
        onClosed()
    }
}
