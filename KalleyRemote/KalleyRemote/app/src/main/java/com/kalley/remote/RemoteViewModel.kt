package com.kalley.remote

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class RemoteShortcut(val id: String, val label: String, val link: String)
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
    var tvName by mutableStateOf(prefs.getString("name", "") ?: "")
        private set
    var savedHost by mutableStateOf(prefs.getString("paired_host", null))
        private set
    val found = mutableStateListOf<TvInfo>()

    private var client: TvClient? = null
    private var pairing: Pairing? = null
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
    fun toggleShortcut(shortcut: RemoteShortcut) {
        if (visibleShortcuts.any { it.id == shortcut.id }) {
            visibleShortcuts.removeAll { it.id == shortcut.id }
        } else {
            visibleShortcuts.add(shortcut)
        }
        prefs.edit().putStringSet("shortcuts", visibleShortcuts.map { it.id }.toSet()).apply()
    }

    fun selectPalette(palette: RemotePalette) {
        selectedPalette = palette
        prefs.edit().putString("palette", palette.id).apply()
    }

    fun showStatus(message: String) {
        status = message
    }

    override fun onCleared() {
        discovery.stop()
        client?.close()
    }
}
