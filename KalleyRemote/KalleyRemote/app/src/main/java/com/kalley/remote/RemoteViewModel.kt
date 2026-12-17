package com.kalley.remote

import android.app.Application
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RemoteShortcut(val id: String, val label: String, val link: String)

enum class Screen { PICK, CODE, REMOTE }

class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("kalley", Context.MODE_PRIVATE)
    val allShortcuts = listOf(
        RemoteShortcut("youtube", "YouTube", "https://www.youtube.com"),
        RemoteShortcut("netflix", "Netflix", "https://www.netflix.com/title"),
        RemoteShortcut("prime", "Prime Video", "https://app.primevideo.com"),
        RemoteShortcut("disney", "Disney+", "https://www.disneyplus.com")
    )
    val visibleShortcuts = mutableStateListOf<RemoteShortcut>().apply {
        val saved = prefs.getStringSet("shortcuts", null)
        addAll(if (saved == null) allShortcuts else allShortcuts.filter { it.id in saved })
    }

    var screen by mutableStateOf(Screen.PICK)
        private set
    var status by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set
    var voiceActive by mutableStateOf(false)
        private set
    var tvName by mutableStateOf(prefs.getString("name", "") ?: "")
        private set
    var savedHost by mutableStateOf(prefs.getString("paired_host", null))
        private set
    val found = mutableStateListOf<TvInfo>()

    private var client: TvClient? = null
    private var pairing: Pairing? = null
    private var voiceJob: Job? = null
    @Volatile private var audioRecord: AudioRecord? = null
    private var host = ""
    private val discovery = Discovery(app) { tv ->
        viewModelScope.launch(Dispatchers.Main) {
            if (found.none { it.host == tv.host }) found.add(tv)
        }
    }

    init {
        discovery.start()
        savedHost?.let { host = it; connectRemote() }
    }

    fun select(tv: TvInfo) {
        host = tv.host
        tvName = tv.name
        if (savedHost == host) connectRemote() else startPairing()
    }

    fun connectManual(ip: String) = select(TvInfo("TV $ip", ip.trim()))

    fun connectSaved() { savedHost?.let { host = it; connectRemote() } }

    fun repair() {
        savedHost?.let { host = it }
        prefs.edit().remove("paired_host").apply()
        savedHost = null
        startPairing()
    }

    private fun startPairing() {
        viewModelScope.launch(Dispatchers.IO) {
            busy = true
            status = "Conectando con la TV…"
            try {
                val p = Pairing(getApplication(), host)
                p.start()
                pairing = p
                status = ""
                screen = Screen.CODE
            } catch (e: Exception) {
                status = "No pude conectar con la TV: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    fun submitCode(code: String) {
        viewModelScope.launch(Dispatchers.IO) {
            busy = true
            status = "Verificando código…"
            try {
                pairing!!.finish(code)
                prefs.edit().putString("paired_host", host).putString("name", tvName).apply()
                savedHost = host
                busy = false
                connectRemote()
            } catch (e: Exception) {
                status = e.message ?: "Error al emparejar"
                busy = false
            }
        }
    }

    fun cancelPairing() {
        pairing?.cancel()
        pairing = null
        status = ""
        screen = Screen.PICK
    }

    fun connectRemote() {
        viewModelScope.launch(Dispatchers.IO) {
            busy = true
            status = "Conectando…"
            try {
                client?.close()
                val c = TvClient(host, getApplication()) { connected = false }
                c.connect()
                client = c
                connected = true
                status = ""
                screen = Screen.REMOTE
            } catch (e: Exception) {
                screen = Screen.PICK
                status = "No pude conectar. ¿La TV está encendida y en el mismo Wi-Fi?"
            } finally {
                busy = false
            }
        }
    }

    fun disconnect() {
        client?.close()
        client = null
        connected = false
        status = ""
        screen = Screen.PICK
    }

    fun key(code: Int) { client?.key(code) }
    fun launch(link: String) { client?.launch(link) }
    fun text(s: String) { client?.text(s) }

    fun toggleShortcut(shortcut: RemoteShortcut) {
        if (visibleShortcuts.any { it.id == shortcut.id }) {
            visibleShortcuts.removeAll { it.id == shortcut.id }
        } else {
            visibleShortcuts.add(shortcut)
        }
        prefs.edit().putStringSet("shortcuts", visibleShortcuts.map { it.id }.toSet()).apply()
    }

    fun showStatus(message: String) {
        status = message
    }

    fun startVoice() {
        if (voiceJob?.isActive == true) return
        voiceJob = viewModelScope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            val activeClient = client
            try {
                if (activeClient == null || !activeClient.startVoice()) {
                    throw IllegalStateException("La TV no inició el asistente de voz.")
                }
                val minimum = AudioRecord.getMinBufferSize(
                    8000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                if (minimum <= 0) throw IllegalStateException("No se pudo inicializar el micrófono.")
                val activeRecorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    8000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimum, 8192)
                )
                if (activeRecorder.state != AudioRecord.STATE_INITIALIZED) {
                    activeRecorder.release()
                    throw IllegalStateException("El micrófono no está disponible.")
                }
                recorder = activeRecorder
                audioRecord = activeRecorder
                activeRecorder.startRecording()
                withContext(Dispatchers.Main) {
                    voiceActive = true
                    status = "Asistente escuchando…"
                }
                val buffer = ByteArray(8192)
                while (currentCoroutineContext().isActive) {
                    val count = activeRecorder.read(buffer, 0, buffer.size)
                    if (count < 0) throw IllegalStateException("No se pudo leer el micrófono ($count).")
                    if (count > 0) activeClient.sendVoiceSamples(buffer.copyOf(count))
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main) {
                        status = e.message ?: "No se pudo iniciar el asistente de voz."
                    }
                }
            } finally {
                audioRecord = null
                try {
                    if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                } catch (_: IllegalStateException) {}
                recorder?.release()
                activeClient?.endVoice()
                withContext(NonCancellable + Dispatchers.Main) {
                    voiceActive = false
                    if (status == "Asistente escuchando…") status = ""
                }
            }
        }
    }

    fun stopVoice() {
        voiceJob?.cancel()
        try {
            if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) audioRecord?.stop()
        } catch (_: IllegalStateException) {}
    }

    override fun onCleared() {
        stopVoice()
        discovery.stop()
        client?.close()
    }
}
