package com.kalley.remote

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class Screen { PICK, CODE, REMOTE }

class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("kalley", Context.MODE_PRIVATE)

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
    fun text(s: String) { client?.text(s) }

    override fun onCleared() {
        discovery.stop()
        client?.close()
    }
}
