package com.kalley.remote

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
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

private val LocalRemotePalette = staticCompositionLocalOf {
    RemotePalette(
        "midnight", "Azul noche", Color(0xFFF3F6FB), Color.White, Color(0xFF16345C),
        Color(0xFF17263C), Color(0xFF607086), light = true
    )
}
private val StatusRed = Color(0xFFE5484D)
private val StatusGreen = Color(0xFF3DD68C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            App()
        }
    }
}

@Composable
fun App(vm: RemoteViewModel = viewModel()) {
    val palette = vm.selectedPalette
    CompositionLocalProvider(LocalRemotePalette provides palette) {
        val colorScheme = if (palette.light) {
            lightColorScheme(
                primary = palette.accent,
                background = palette.background,
                surface = palette.surface,
                onBackground = palette.foreground,
                onSurface = palette.foreground
            )
        } else {
            darkColorScheme(
                primary = palette.accent,
                background = palette.background,
                surface = palette.surface,
                onBackground = palette.foreground,
                onSurface = palette.foreground
            )
        }
        MaterialTheme(colorScheme = colorScheme) {
            Box(Modifier.fillMaxSize().background(palette.background).systemBarsPadding().imePadding()) {
                when (vm.screen) {
                    Screen.PICK -> PickScreen(vm)
                    Screen.CODE -> CodeScreen(vm)
                    Screen.REMOTE -> RemoteScreen(vm)
                }
            }
        }
    }
}

@Composable
fun PickScreen(vm: RemoteViewModel) {
    val palette = LocalRemotePalette.current
    var ip by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Kalley Remote", color = palette.foreground, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (vm.status.isNotBlank()) Text(vm.status, color = Color(0xFFFFB454))
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        vm.savedHost?.let { h ->
            Button(onClick = { vm.connectSaved() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Conectar a ${vm.tvName.ifBlank { h }}")
            }
            TextButton(onClick = { vm.repair() }) { Text("Emparejar de nuevo") }
        }

        Text("TVs en tu Wi-Fi", color = palette.secondary, fontSize = 14.sp)
        if (vm.found.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Buscando…", color = palette.secondary)
            }
        }
        vm.found.forEach { tv ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.surface)
                    .clickable { vm.select(tv) }.padding(16.dp)
            ) {
                Text(tv.name, color = palette.foreground, fontWeight = FontWeight.SemiBold)
                Text(tv.host, color = palette.secondary, fontSize = 13.sp)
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
    val palette = LocalRemotePalette.current
    var code by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Emparejar", color = palette.foreground, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Escribe el código de 6 caracteres que aparece ahora en la pantalla de tu TV.", color = palette.secondary)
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
    val palette = LocalRemotePalette.current
    val haptic = LocalHapticFeedback.current
    fun key(c: Int) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.key(c) }
    var text by remember { mutableStateOf("") }
    var editingControls by remember { mutableStateOf(false) }
    var channelMode by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.startVoice()
        } else {
            vm.showStatus("Se necesita permiso de micrófono para usar el asistente.")
        }
    }

    fun toggleVoice() {
        if (vm.voiceActive) {
            vm.stopVoice()
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.startVoice()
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
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (vm.connected) StatusGreen else StatusRed))
            Spacer(Modifier.width(8.dp))
            Text(
                vm.tvName.ifBlank { "Mi TV" }, color = palette.foreground, fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { vm.disconnect() }) { Text("Cambiar") }
            RoundBtn("⏻", 52.dp, palette, StatusRed) { key(KeyEvent.KEYCODE_POWER) }
            RoundBtn("⚙", 48.dp, palette) { editingControls = true }
        }
        if (vm.status.isNotBlank()) Text(vm.status, color = Color(0xFFFFB454), fontSize = 13.sp)
        if (!vm.connected) {
            Button(onClick = { vm.connectRemote() }, enabled = !vm.busy) { Text("Desconectado · Reconectar") }
        }

        vm.visibleSections.forEach { section ->
            when (section.id) {
                "navigation" -> {
                    TextButton(onClick = { channelMode = !channelMode }) {
                        Text(if (channelMode) "Flechas: canales" else "Flechas: navegar")
                    }
                    DPad(palette) {
                        when {
                            channelMode && it == KeyEvent.KEYCODE_DPAD_UP -> key(KeyEvent.KEYCODE_CHANNEL_UP)
                            channelMode && it == KeyEvent.KEYCODE_DPAD_DOWN -> key(KeyEvent.KEYCODE_CHANNEL_DOWN)
                            else -> key(it)
                        }
                    }
                }
                "system" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    IconBtn(Icons.AutoMirrored.Filled.ArrowBack, palette) { key(KeyEvent.KEYCODE_BACK) }
                    IconBtn(Icons.Default.Home, palette) { key(KeyEvent.KEYCODE_HOME) }
                }
                "volume" -> Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Rocker("VOL", { key(KeyEvent.KEYCODE_VOLUME_UP) }, { key(KeyEvent.KEYCODE_VOLUME_DOWN) }, palette)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillBtn("Silencio", 104.dp, palette) { key(KeyEvent.KEYCODE_VOLUME_MUTE) }
                        PillBtn("Entrada", 104.dp, palette) { key(KeyEvent.KEYCODE_TV_INPUT) }
                        PillBtn("Ajustes TV", 104.dp, palette) { key(KeyEvent.KEYCODE_SETTINGS) }
                    }
                }
                "media" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RoundBtn("⏮", 52.dp, palette) { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                    RoundBtn("⏪", 52.dp, palette) { key(KeyEvent.KEYCODE_MEDIA_REWIND) }
                    RoundBtn("⏸", 52.dp, palette, palette.accent) { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                    RoundBtn("⏩", 52.dp, palette) { key(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) }
                    RoundBtn("⏭", 52.dp, palette) { key(KeyEvent.KEYCODE_MEDIA_NEXT) }
                }
                "shortcuts" -> Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    vm.visibleShortcuts.forEach { shortcut ->
                        val width = if (shortcut.label.length > 10) 118.dp else 100.dp
                        PillBtn(shortcut.label, width, palette) { vm.launch(shortcut.link) }
                    }
                }
                "text" -> Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        placeholder = { Text("Texto para la TV") },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { toggleVoice() }, enabled = vm.connected) {
                        Text(if (vm.voiceActive) "⏸" else "🎙", fontSize = 22.sp)
                    }
                    Button(
                        onClick = {
                            vm.text(text)
                            text = ""
                            vm.showStatus("Comando de texto enviado a la TV.")
                        },
                        enabled = text.isNotBlank() && vm.connected
                    ) { Text("Enviar") }
                    OutlinedButton(onClick = { key(KeyEvent.KEYCODE_DEL) }) { Text("⌫") }
                }
            }
        }
    }

    if (editingControls) {
        AlertDialog(
            onDismissRequest = { editingControls = false },
            title = { Text("Personalizar control") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    Text("Secciones: mostrar, ocultar y ordenar")
                    vm.allSections.forEach { section ->
                        val index = vm.visibleSections.indexOfFirst { it.id == section.id }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(index >= 0, onCheckedChange = { vm.toggleSection(section) })
                            Text(section.title, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.moveSection(section, -1) }, enabled = index > 0) { Text("↑") }
                            TextButton(
                                onClick = { vm.moveSection(section, 1) },
                                enabled = index >= 0 && index < vm.visibleSections.lastIndex
                            ) { Text("↓") }
                        }
                    }
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    Text("Color de la aplicación")
                    vm.palettes.forEach { paletteOption ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = vm.selectedPalette.id == paletteOption.id,
                                onClick = { vm.selectPalette(paletteOption) }
                            )
                            Box(Modifier.size(22.dp).clip(CircleShape).background(paletteOption.accent))
                            Spacer(Modifier.width(10.dp))
                            Text(paletteOption.title)
                        }
                    }
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    Text("Accesos directos")
                    vm.allShortcuts.forEach { shortcut ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = vm.visibleShortcuts.any { it.id == shortcut.id },
                                onCheckedChange = { vm.toggleShortcut(shortcut) }
                            )
                            Text(shortcut.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingControls = false }) { Text("Listo") }
            }
        )
    }
}

@Composable
fun DPad(palette: RemotePalette, onKey: (Int) -> Unit) {
    Box(Modifier.size(260.dp).clip(CircleShape).background(palette.surface), Alignment.Center) {
        Arrow(Icons.Default.KeyboardArrowUp, Alignment.TopCenter, palette) { onKey(KeyEvent.KEYCODE_DPAD_UP) }
        Arrow(Icons.Default.KeyboardArrowDown, Alignment.BottomCenter, palette) { onKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        Arrow(Icons.Default.KeyboardArrowLeft, Alignment.CenterStart, palette) { onKey(KeyEvent.KEYCODE_DPAD_LEFT) }
        Arrow(Icons.Default.KeyboardArrowRight, Alignment.CenterEnd, palette) { onKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(palette.accent).clickable { onKey(KeyEvent.KEYCODE_DPAD_CENTER) },
            Alignment.Center
        ) { Text("OK", color = if (palette.light) Color.White else palette.foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun BoxScope.Arrow(icon: ImageVector, al: Alignment, palette: RemotePalette, onClick: () -> Unit) {
    Box(
        Modifier.align(al).padding(8.dp).size(64.dp).clip(CircleShape).clickable(onClick = onClick),
        Alignment.Center
    ) { Icon(icon, null, tint = palette.accent, modifier = Modifier.size(40.dp)) }
}

@Composable
fun RoundBtn(label: String, size: Dp, palette: RemotePalette, color: Color = palette.surface, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(color).clickable(onClick = onClick), Alignment.Center) {
        Text(label, color = if (color == palette.accent || color == StatusRed) Color.White else palette.foreground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun IconBtn(icon: ImageVector, palette: RemotePalette, onClick: () -> Unit) {
    Box(Modifier.size(64.dp).clip(CircleShape).background(palette.surface).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, null, tint = palette.accent, modifier = Modifier.size(30.dp))
    }
}

@Composable
fun PillBtn(label: String, width: Dp, palette: RemotePalette, onClick: () -> Unit) {
    Box(
        Modifier.width(width).height(44.dp).clip(RoundedCornerShape(22.dp)).background(palette.surface).clickable(onClick = onClick),
        Alignment.Center
    ) { Text(label, color = palette.foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun Rocker(label: String, up: () -> Unit, down: () -> Unit, palette: RemotePalette) {
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(38.dp)).background(palette.surface),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().height(72.dp).clickable(onClick = up), Alignment.Center) {
            Text("+", color = palette.foreground, fontSize = 30.sp)
        }
        Text(label, color = palette.secondary, fontSize = 12.sp)
        Box(Modifier.fillMaxWidth().height(72.dp).clickable(onClick = down), Alignment.Center) {
            Text("−", color = palette.foreground, fontSize = 30.sp)
        }
    }
}
