package com.kalley.remote

import android.app.Application
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.ui.graphics.Color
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
data class RemoteSection(val id: String, val title: String)
data class RemotePalette(
    val id: String,
    val title: String,
    val background: Color,
    val surface: Color,
    val accent: Color,
    val foreground: Color,
    val secondary: Color,
    val light: Boolean = false
)

enum class Screen { PICK, CODE, REMOTE }

class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("kalley", Context.MODE_PRIVATE)
    val allSections = listOf(
        RemoteSection("navigation", "Navegación"),
        RemoteSection("system", "Atrás e Inicio"),
        RemoteSection("volume", "Volumen y TV"),
        RemoteSection("media", "Reproductor"),
        RemoteSection("shortcuts", "Accesos directos"),
        RemoteSection("text", "Texto y voz")
    )
    val visibleSections = mutableStateListOf<RemoteSection>().apply {
        val saved = prefs.getString("section_order", null)
        val ordered = saved?.split(",")?.mapNotNull { id -> allSections.find { it.id == id } }
        addAll(ordered.orEmpty() + allSections.filter { section -> ordered?.none { it.id == section.id } != false })
        val hidden = prefs.getStringSet("hidden_sections", emptySet()).orEmpty()
        removeAll { it.id in hidden }
    }
    val palettes = listOf(
        RemotePalette(
            "midnight", "Azul noche", Color(0xFF080F1D), Color(0xFF172338), Color(0xFF58A6FF),
            Color(0xFFF5F7FB), Color(0xFFB8C5D8)
        ),
        RemotePalette(
            "ocean", "Océano", Color(0xFF071A2E), Color(0xFF102A45), Color(0xFF44B5D9),
            Color.White, Color(0xFFB8C8D8)
        ),
        RemotePalette(
            "violet", "Violeta", Color(0xFF171222), Color(0xFF261B36), Color(0xFFB58BFA),
            Color.White, Color(0xFFC9BCD9)
        ),
        RemotePalette(
            "forest", "Bosque", Color(0xFF101D19), Color(0xFF1B2B25), Color(0xFF64C49A),
            Color.White, Color(0xFFB9C9C0)
        ),
        RemotePalette(
            "rose", "Rosa", Color(0xFF25151D), Color(0xFF38202B), Color(0xFFF18AA8),
            Color.White, Color(0xFFD4C0C8)
        )
    )
    var selectedPalette by mutableStateOf(
        palettes.find { it.id == prefs.getString("palette", "midnight") } ?: palettes.first()
    )
        private set
    val allShortcuts = listOf(
        RemoteShortcut("youtube", "YouTube", "https://www.youtube.com"),
        RemoteShortcut("netflix", "Netflix", "https://www.netflix.com/title"),
        RemoteShortcut("prime", "Prime Video", "https://app.primevideo.com"),
        RemoteShortcut("disney", "Disney+", "https://www.disneyplus.com"),
        RemoteShortcut("spotify", "Spotify", "https://open.spotify.com")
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
    var textFieldActive by mutableStateOf(false)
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
                stopVoice()
                client?.close()
                val c = TvClient(
                    host,
                    getApplication(),
                    onClosed = { connected = false },
                    onTextFieldChanged = { active ->
                        viewModelScope.launch(Dispatchers.Main) { textFieldActive = active }
                    }
                )
                c.connect()
                client = c
                connected = true
                textFieldActive = false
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
        stopVoice()
        client?.close()
        client = null
        connected = false
        textFieldActive = false
        status = ""
        screen = Screen.PICK
    }

    fun key(code: Int) { client?.key(code) }
    fun launch(link: String) { client?.launch(link) }
    fun text(s: String): Boolean = client?.text(s) ?: false

    fun toggleShortcut(shortcut: RemoteShortcut) {
        if (visibleShortcuts.any { it.id == shortcut.id }) {
            visibleShortcuts.removeAll { it.id == shortcut.id }
        } else {
            visibleShortcuts.add(shortcut)
        }
        prefs.edit().putStringSet("shortcuts", visibleShortcuts.map { it.id }.toSet()).apply()
    }

    fun toggleSection(section: RemoteSection) {
        if (visibleSections.any { it.id == section.id }) {
            visibleSections.removeAll { it.id == section.id }
        } else {
            val savedOrder = prefs.getString("section_order", null)?.split(",").orEmpty()
            val index = savedOrder.indexOf(section.id).takeIf { it >= 0 }?.coerceAtMost(visibleSections.size)
                ?: visibleSections.size
            visibleSections.add(index, section)
        }
        persistSections()
    }

    fun moveSection(section: RemoteSection, direction: Int) {
        val index = visibleSections.indexOfFirst { it.id == section.id }
        val target = index + direction
        if (index < 0 || target !in visibleSections.indices) return
        val item = visibleSections.removeAt(index)
        visibleSections.add(target, item)
        persistSections()
    }

    private fun persistSections() {
        val hidden = allSections.filter { section -> visibleSections.none { it.id == section.id } }.map { it.id }.toSet()
        prefs.edit()
            .putString("section_order", visibleSections.joinToString(",") { it.id })
            .putStringSet("hidden_sections", hidden)
            .apply()
    }

    fun selectPalette(palette: RemotePalette) {
        selectedPalette = palette
        prefs.edit().putString("palette", palette.id).apply()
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
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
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
                var speechDetected = false
                var silentFrames = 0
                var framesWithoutSpeech = 0
                while (currentCoroutineContext().isActive) {
                    val count = activeRecorder.read(buffer, 0, buffer.size)
                    if (!currentCoroutineContext().isActive) break
                    if (count < 0) throw IllegalStateException("No se pudo leer el micrófono ($count).")
                    if (count > 0) {
                        activeClient.sendVoiceSamples(buffer.copyOf(count))
                        var energy = 0L
                        var sampleCount = 0
                        var index = 0
                        while (index + 1 < count) {
                            val sample = ((buffer[index + 1].toInt() shl 8) or (buffer[index].toInt() and 0xFF)).toShort().toInt()
                            energy += sample.toLong() * sample
                            sampleCount++
                            index += 2
                        }
                        val rms = if (sampleCount == 0) 0.0 else kotlin.math.sqrt(energy.toDouble() / sampleCount)
                        framesWithoutSpeech++
                        if (rms > 450) {
                            speechDetected = true
                            silentFrames = 0
                        } else if (speechDetected) {
                            silentFrames++
                        }
                        if ((speechDetected && silentFrames >= 8) || (!speechDetected && framesWithoutSpeech >= 64)) break
                    }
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
