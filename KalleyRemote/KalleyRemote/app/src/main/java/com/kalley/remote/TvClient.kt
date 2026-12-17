package com.kalley.remote

import android.content.Context
import android.view.KeyEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** Conexión de control remoto con Android TV (puerto 6466). */
class TvClient(private val host: String, private val context: Context, private val onClosed: () -> Unit) {
    private var sock: SSLSocket? = null
    private val writer = Executors.newSingleThreadExecutor()
    private val ready = CountDownLatch(1)
    @Volatile private var ok = false
    @Volatile private var closed = false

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
                m.blobs.containsKey(1) -> send {
                    msg(1) {
                        varint(1, 622)
                        msg(2) {
                            str(1, "Kalley Remote"); str(2, "Kalley"); varint(3, 1)
                            str(4, "1"); str(5, "com.kalley.remote"); str(6, "1.0.0")
                        }
                    }
                }
                m.blobs.containsKey(2) -> {
                    send { msg(2) { varint(1, 622) } }
                    ok = true
                    ready.countDown()
                }
                m.blobs.containsKey(8) -> {
                    val v = PbReader(m.blobs[8]!!).ints[1] ?: 0L
                    send { msg(9) { varint(1, v) } }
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

    fun key(code: Int) = send { msg(10) { varint(1, code.toLong()); varint(2, 3) } }

    fun launch(link: String) = send { msg(90) { str(1, link) } }

    fun text(s: String) {
        for (ch in s.lowercase()) {
            val k = when (ch) {
                in 'a'..'z' -> KeyEvent.KEYCODE_A + (ch - 'a')
                in '0'..'9' -> KeyEvent.KEYCODE_0 + (ch - '0')
                ' ' -> KeyEvent.KEYCODE_SPACE
                '\n' -> KeyEvent.KEYCODE_ENTER
                '.' -> KeyEvent.KEYCODE_PERIOD
                ',' -> KeyEvent.KEYCODE_COMMA
                '-' -> KeyEvent.KEYCODE_MINUS
                '@' -> KeyEvent.KEYCODE_AT
                else -> -1
            }
            if (k > 0) key(k)
        }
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
