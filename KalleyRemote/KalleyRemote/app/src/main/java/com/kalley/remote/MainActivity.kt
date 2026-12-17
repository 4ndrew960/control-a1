package com.kalley.remote

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

val BG = Color(0xFF0E1014)
val SURF = Color(0xFF1C2028)
val ACC = Color(0xFF4F8CFF)
val RED = Color(0xFFE5484D)
val GREEN = Color(0xFF3DD68C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = ACC, background = BG, surface = SURF)) {
                App()
            }
        }
    }
}

@Composable
fun App(vm: RemoteViewModel = viewModel()) {
    Box(Modifier.fillMaxSize().background(BG).systemBarsPadding().imePadding()) {
        when (vm.screen) {
            Screen.PICK -> PickScreen(vm)
            Screen.CODE -> CodeScreen(vm)
            Screen.REMOTE -> RemoteScreen(vm)
        }
    }
}

@Composable
fun PickScreen(vm: RemoteViewModel) {
    var ip by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Kalley Remote", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (vm.status.isNotBlank()) Text(vm.status, color = Color(0xFFFFB454))
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        vm.savedHost?.let { h ->
            Button(onClick = { vm.connectSaved() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Conectar a ${vm.tvName.ifBlank { h }}")
            }
            TextButton(onClick = { vm.repair() }) { Text("Emparejar de nuevo") }
        }

        Text("TVs en tu Wi-Fi", color = Color.Gray, fontSize = 14.sp)
        if (vm.found.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Buscando…", color = Color.Gray)
            }
        }
        vm.found.forEach { tv ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SURF)
                    .clickable { vm.select(tv) }.padding(16.dp)
            ) {
                Text(tv.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(tv.host, color = Color.Gray, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = ip, onValueChange = { ip = it }, singleLine = true,
            label = { Text("O escribe la IP de la TV (ej. 192.168.1.20)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { vm.connectManual(ip) }, enabled = ip.isNotBlank() && !vm.busy) { Text("Conectar") }
    }
}

@Composable
fun CodeScreen(vm: RemoteViewModel) {
    var code by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Emparejar", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Escribe el código de 6 caracteres que aparece ahora en la pantalla de tu TV.", color = Color.LightGray)
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter { c -> c.isLetterOrDigit() }.uppercase().take(6) },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 28.sp, letterSpacing = 6.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth()
        )
        if (vm.status.isNotBlank()) Text(vm.status, color = Color(0xFFFFB454))
        Button(
            onClick = { vm.submitCode(code) },
            enabled = code.length == 6 && !vm.busy,
            modifier = Modifier.fillMaxWidth().height(54.dp)
        ) { Text("Vincular") }
        TextButton(onClick = { vm.cancelPairing() }) { Text("Cancelar") }
    }
}

@Composable
fun RemoteScreen(vm: RemoteViewModel) {
    val haptic = LocalHapticFeedback.current
    fun key(c: Int) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.key(c) }
    var text by remember { mutableStateOf("") }
    var voiceStatus by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val speechRecognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else {
            null
        }
    }
    DisposableEffect(speechRecognizer) {
        onDispose { speechRecognizer?.destroy() }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceStatus = ""
            listening = true
            startVoiceRecognition(speechRecognizer, { text = it }, { voiceStatus = it }) {
                listening = false
            }
        } else {
            voiceStatus = "Se necesita permiso de micrófono para dictar."
        }
    }

    fun listen() {
        if (speechRecognizer == null) {
            voiceStatus = "El reconocimiento de voz no está disponible en este dispositivo."
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            listening = true
            voiceStatus = ""
            startVoiceRecognition(speechRecognizer, { text = it }, { voiceStatus = it }) {
                listening = false
            }
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (vm.connected) GREEN else RED))
            Spacer(Modifier.width(8.dp))
            Text(
                vm.tvName.ifBlank { "Mi TV" }, color = Color.White, fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { vm.disconnect() }) { Text("Cambiar") }
            RoundBtn("⏻", 52.dp, RED) { key(KeyEvent.KEYCODE_POWER) }
        }
        if (!vm.connected) {
            Button(onClick = { vm.connectRemote() }, enabled = !vm.busy) { Text("Desconectado · Reconectar") }
        }

        DPad { key(it) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconBtn(Icons.AutoMirrored.Filled.ArrowBack) { key(KeyEvent.KEYCODE_BACK) }
            IconBtn(Icons.Default.Home) { key(KeyEvent.KEYCODE_HOME) }
            IconBtn(Icons.Default.Menu) { key(KeyEvent.KEYCODE_MENU) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Rocker("VOL", { key(KeyEvent.KEYCODE_VOLUME_UP) }, { key(KeyEvent.KEYCODE_VOLUME_DOWN) })
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PillBtn("Silencio", 104.dp) { key(KeyEvent.KEYCODE_VOLUME_MUTE) }
                PillBtn("Entrada", 104.dp) { key(KeyEvent.KEYCODE_TV_INPUT) }
                PillBtn("Ajustes", 104.dp) { key(KeyEvent.KEYCODE_SETTINGS) }
            }
            Rocker("CH", { key(KeyEvent.KEYCODE_CHANNEL_UP) }, { key(KeyEvent.KEYCODE_CHANNEL_DOWN) })
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundBtn("⏮", 52.dp) { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
            RoundBtn("⏪", 52.dp) { key(KeyEvent.KEYCODE_MEDIA_REWIND) }
            RoundBtn("⏯", 52.dp, ACC) { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
            RoundBtn("⏩", 52.dp) { key(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) }
            RoundBtn("⏭", 52.dp) { key(KeyEvent.KEYCODE_MEDIA_NEXT) }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillBtn("YouTube", 100.dp) { vm.launch("https://www.youtube.com") }
            PillBtn("Netflix", 100.dp) { vm.launch("https://www.netflix.com/title") }
            PillBtn("Prime Video", 110.dp) { vm.launch("https://app.primevideo.com") }
            PillBtn("Disney+", 100.dp) { vm.launch("https://www.disneyplus.com") }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text("Escribir en la TV") }, modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { listen() }, enabled = !listening) {
                Icon(Icons.Default.Mic, contentDescription = "Dictar texto")
            }
            Button(onClick = { vm.text(text + "\n"); text = "" }) { Text("Enviar") }
            OutlinedButton(onClick = { key(KeyEvent.KEYCODE_DEL) }) { Text("⌫") }
        }
        if (voiceStatus.isNotBlank()) {
            Text(voiceStatus, color = Color.LightGray, fontSize = 13.sp)
        }
    }
}

private fun startVoiceRecognition(
    recognizer: SpeechRecognizer?,
    onText: (String) -> Unit,
    onStatus: (String) -> Unit,
    onFinished: () -> Unit
) {
    if (recognizer == null) {
        onStatus("El reconocimiento de voz no está disponible en este dispositivo.")
        onFinished()
        return
    }

    recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { onStatus("Escuchando…") }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            onStatus(
                when (error) {
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No se detectó voz. Inténtalo otra vez."
                    SpeechRecognizer.ERROR_NO_MATCH -> "No entendí lo que dijiste. Inténtalo otra vez."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Falta permiso para usar el micrófono."
                    else -> "No se pudo reconocer la voz. Inténtalo otra vez."
                }
            )
            onFinished()
        }
        override fun onResults(results: Bundle?) {
            val spokenText = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            if (spokenText.isNotBlank()) {
                onText(spokenText)
                onStatus("Texto reconocido. Pulsa Enviar para escribirlo en la TV.")
            } else {
                onStatus("No se reconoció texto. Inténtalo otra vez.")
            }
            onFinished()
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    })

    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-ES")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
    }
    try {
        recognizer.startListening(intent)
    } catch (e: Exception) {
        onStatus("No se pudo iniciar el micrófono: ${e.message ?: e.javaClass.simpleName}")
        onFinished()
    }
}

@Composable
fun DPad(onKey: (Int) -> Unit) {
    Box(Modifier.size(260.dp).clip(CircleShape).background(SURF), Alignment.Center) {
        Arrow(Icons.Default.KeyboardArrowUp, Alignment.TopCenter) { onKey(KeyEvent.KEYCODE_DPAD_UP) }
        Arrow(Icons.Default.KeyboardArrowDown, Alignment.BottomCenter) { onKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        Arrow(Icons.Default.KeyboardArrowLeft, Alignment.CenterStart) { onKey(KeyEvent.KEYCODE_DPAD_LEFT) }
        Arrow(Icons.Default.KeyboardArrowRight, Alignment.CenterEnd) { onKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(ACC).clickable { onKey(KeyEvent.KEYCODE_DPAD_CENTER) },
            Alignment.Center
        ) { Text("OK", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun BoxScope.Arrow(icon: ImageVector, al: Alignment, onClick: () -> Unit) {
    Box(
        Modifier.align(al).padding(8.dp).size(64.dp).clip(CircleShape).clickable(onClick = onClick),
        Alignment.Center
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
}

@Composable
fun RoundBtn(label: String, size: Dp, color: Color = SURF, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(color).clickable(onClick = onClick), Alignment.Center) {
        Text(label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun IconBtn(icon: ImageVector, onClick: () -> Unit) {
    Box(Modifier.size(64.dp).clip(CircleShape).background(SURF).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

@Composable
fun PillBtn(label: String, width: Dp, onClick: () -> Unit) {
    Box(
        Modifier.width(width).height(44.dp).clip(RoundedCornerShape(22.dp)).background(SURF).clickable(onClick = onClick),
        Alignment.Center
    ) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun Rocker(label: String, up: () -> Unit, down: () -> Unit) {
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(38.dp)).background(SURF),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().height(72.dp).clickable(onClick = up), Alignment.Center) {
            Text("+", color = Color.White, fontSize = 30.sp)
        }
        Text(label, color = Color.Gray, fontSize = 12.sp)
        Box(Modifier.fillMaxWidth().height(72.dp).clickable(onClick = down), Alignment.Center) {
            Text("−", color = Color.White, fontSize = 30.sp)
        }
    }
}
