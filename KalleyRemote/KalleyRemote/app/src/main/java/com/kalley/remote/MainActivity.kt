package com.kalley.remote

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

private val LocalRemotePalette = staticCompositionLocalOf {
    RemotePalette(
        "midnight", "Azul noche", Color(0xFF080F1D), Color(0xFF172338), Color(0xFF58A6FF),
        Color(0xFFF5F7FB), Color(0xFFB8C5D8)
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
    var pendingVoiceText by remember { mutableStateOf("") }
    var editingLayout by remember { mutableStateOf(false) }
    var showTouchpad by remember { mutableStateOf(false) }
    var selectedSettings by remember { mutableStateOf<String?>(null) }
    var channelMode by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val recognized = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (result.resultCode == android.app.Activity.RESULT_OK && recognized.isNotEmpty()) {
            if (vm.textFieldActive) {
                text = recognized
                vm.showStatus("Voz reconocida. Revisa y envía el texto a la TV.")
            } else {
                pendingVoiceText = recognized
                vm.showStatus("Voz reconocida: $recognized. La TV debe tener un campo de texto activo.")
            }
        } else if (result.resultCode == android.app.Activity.RESULT_OK) {
            vm.showStatus("No se reconoció voz. Inténtalo otra vez.")
        }
    }

    fun startVoiceRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CO")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-CO")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Habla para escribir en la TV")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            vm.showStatus("No hay un servicio de reconocimiento de voz disponible en este dispositivo.")
        }
    }

    if (editingLayout) {
        LayoutEditor(vm, onBack = { editingLayout = false })
        return
    }
    if (showTouchpad) {
        TouchpadScreen(
            palette = palette,
            onBack = { showTouchpad = false },
            onKey = ::key
        )
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = palette.surface,
                drawerContentColor = palette.foreground
            ) {
                Text(
                    "Kalley Remote",
                    Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
                    color = palette.accent,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                NavigationDrawerItem(
                    label = { Text("Organizar iconos") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        editingLayout = true
                    },
                    icon = { Text("☷", color = palette.accent) }
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    "AJUSTES DEL CONTROL",
                    Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    color = palette.secondary,
                    fontSize = 12.sp
                )
                NavigationDrawerItem(
                    label = { Text("Accesos directos") },
                    selected = false,
                    onClick = {
                        selectedSettings = "shortcuts"
                        scope.launch { drawerState.close() }
                    }
                )
                NavigationDrawerItem(
                    label = { Text("Secciones visibles") },
                    selected = false,
                    onClick = {
                        selectedSettings = "sections"
                        scope.launch { drawerState.close() }
                    }
                )
                NavigationDrawerItem(
                    label = { Text("Colores y tema") },
                    selected = false,
                    onClick = {
                        selectedSettings = "palette"
                        scope.launch { drawerState.close() }
                    }
                )
                NavigationDrawerItem(
                    label = { Text("Reconectar TV") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        vm.connectRemote()
                    }
                )
            }
        }
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = palette.surface.copy(alpha = 0.94f),
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.secondary.copy(alpha = 0.28f)),
                shadowElevation = 8.dp
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                        Icon(Icons.Default.Menu, contentDescription = "Abrir ajustes", tint = palette.secondary)
                    }
                    Text("▣", color = palette.secondary, fontSize = 27.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            vm.tvName.ifBlank { "Mi TV" }, color = palette.foreground,
                            fontSize = 18.sp, fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (vm.connected) StatusGreen else StatusRed))
                            Spacer(Modifier.width(6.dp))
                            Text(if (vm.connected) "Conectado" else "Desconectado", color = palette.secondary, fontSize = 13.sp)
                        }
                    }
                    IconButton(onClick = { showTouchpad = true }, enabled = vm.connected) {
                        Image(
                            painterResource(R.drawable.ic_touchpad),
                            contentDescription = "Panel táctil",
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    SpriteButton(R.drawable.ic_power, 52.dp, "Encendido") { key(KeyEvent.KEYCODE_POWER) }
                }
            }
            if (vm.status.isNotBlank()) Text(vm.status, color = Color(0xFFFFB454), fontSize = 13.sp)
            if (!vm.connected) {
                Button(onClick = { vm.connectRemote() }, enabled = !vm.busy) { Text("Desconectado · Reconectar") }
            }

            val visibleIds = vm.visibleSections.map { it.id }.toSet()
            if ("navigation" in visibleIds) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { channelMode = !channelMode }) {
                        Text(if (channelMode) "Canales" else "Navegar", color = palette.secondary)
                    }
                }
                DPad(palette) {
                    when {
                        channelMode && it == KeyEvent.KEYCODE_DPAD_UP -> key(KeyEvent.KEYCODE_CHANNEL_UP)
                        channelMode && it == KeyEvent.KEYCODE_DPAD_DOWN -> key(KeyEvent.KEYCODE_CHANNEL_DOWN)
                        else -> key(it)
                    }
                }
            }

            if ("system" in visibleIds || "text" in visibleIds || "volume" in visibleIds) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if ("system" in visibleIds) {
                        RemoteActionButton("Atrás", "↶", palette) { key(KeyEvent.KEYCODE_BACK) }
                        RemoteActionButton("Inicio", "⌂", palette) { key(KeyEvent.KEYCODE_HOME) }
                    }
                    if ("text" in visibleIds) {
                        RemoteActionButton(
                            "Voz",
                            "🎙",
                            palette,
                            emphasized = true,
                            onClick = {
                                if (vm.connected) startVoiceRecognition()
                                else vm.showStatus("Conecta con la TV antes de dictar.")
                            }
                        )
                    }
                    if ("volume" in visibleIds) {
                        RemoteActionButton("Entrada", "⇥", palette) { key(KeyEvent.KEYCODE_TV_INPUT) }
                        RemoteActionButton("Ajustes", "⚙", palette) { key(KeyEvent.KEYCODE_SETTINGS) }
                    }
                }
            }

            if ("media" in visibleIds || "volume" in visibleIds) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if ("media" in visibleIds) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(26.dp),
                            color = palette.surface.copy(alpha = 0.9f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, palette.secondary.copy(alpha = 0.24f)),
                            shadowElevation = 6.dp
                        ) {
                            Column(
                                Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    SpriteButton(R.drawable.ic_media_previous, 56.dp, "Anterior") { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                                    SpriteButton(R.drawable.ic_media_pause, 72.dp, "Pausa") { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                                    SpriteButton(R.drawable.ic_media_next, 56.dp, "Siguiente") { key(KeyEvent.KEYCODE_MEDIA_NEXT) }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    SpriteButton(R.drawable.ic_media_rewind, 56.dp, "Retroceder") { key(KeyEvent.KEYCODE_MEDIA_REWIND) }
                                    SpriteButton(R.drawable.ic_media_forward, 56.dp, "Avanzar") { key(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) }
                                }
                            }
                        }
                    }
                    if ("volume" in visibleIds) {
                        Rocker("VOL", { key(KeyEvent.KEYCODE_VOLUME_UP) }, { key(KeyEvent.KEYCODE_VOLUME_DOWN) }, palette)
                    }
                }
            }

            if ("shortcuts" in visibleIds && vm.visibleShortcuts.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    vm.visibleShortcuts.forEach { shortcut ->
                        ShortcutTile(shortcut, palette) { vm.launch(shortcut.link) }
                    }
                }
            }

            if (vm.textFieldActive) {
                val focusRequester = remember { FocusRequester() }
                val keyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(vm.textFieldActive) {
                    focusRequester.requestFocus()
                    keyboard?.show()
                }
                LaunchedEffect(vm.textFieldActive, pendingVoiceText) {
                    if (vm.textFieldActive && pendingVoiceText.isNotEmpty()) {
                        text = pendingVoiceText
                        pendingVoiceText = ""
                        vm.showStatus("Voz reconocida. Revisa y envía el texto a la TV.")
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = palette.surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.accent.copy(alpha = 0.7f))
                ) {
                    Row(
                        Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            singleLine = true,
                            placeholder = { Text("Escribe en la TV") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                if (vm.text(text)) {
                                    text = ""
                                    keyboard?.hide()
                                } else {
                                    vm.showStatus("No se pudo enviar. Vuelve a seleccionar el campo de texto en la TV.")
                                }
                            }),
                            modifier = Modifier.weight(1f).focusRequester(focusRequester)
                        )
                        IconButton(onClick = {
                            if (vm.text(text)) {
                                text = ""
                                keyboard?.hide()
                            } else {
                                vm.showStatus("No se pudo enviar. Vuelve a seleccionar el campo de texto en la TV.")
                            }
                        }) {
                            Text("➤", color = palette.accent, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
    }

    selectedSettings?.let { setting ->
        AlertDialog(
            onDismissRequest = { selectedSettings = null },
            title = {
                Text(
                    when (setting) {
                        "shortcuts" -> "Accesos directos"
                        "sections" -> "Secciones visibles"
                        else -> "Colores y tema"
                    }
                )
            },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    when (setting) {
                        "shortcuts" -> {
                            Text("Elige qué accesos aparecen en el control.")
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
                        "sections" -> {
                            Text("Muestra u oculta grupos. Para mover iconos, usa Organizar iconos.")
                            vm.allSections.forEach { section ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = vm.visibleSections.any { it.id == section.id },
                                        onCheckedChange = { vm.toggleSection(section) }
                                    )
                                    Text(section.title)
                                }
                            }
                        }
                        else -> vm.palettes.forEach { paletteOption ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = vm.selectedPalette.id == paletteOption.id,
                                    onClick = { vm.selectPalette(paletteOption) }
                                )
                                Box(Modifier.size(24.dp).clip(CircleShape).background(paletteOption.accent))
                                Spacer(Modifier.width(10.dp))
                                Text(paletteOption.title)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedSettings = null }) { Text("Listo") }
            }
        )
    }
}

@Composable
private fun TouchpadScreen(
    palette: RemotePalette,
    onBack: () -> Unit,
    onKey: (Int) -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(palette.background).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Volver") }
            Text(
                "Panel táctil",
                color = palette.foreground,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Image(painterResource(R.drawable.ic_touchpad), "Panel táctil", Modifier.size(44.dp))
        }
        Text("Desliza para navegar · toca para seleccionar", color = palette.secondary)
        var dragX by remember { mutableFloatStateOf(0f) }
        var dragY by remember { mutableFloatStateOf(0f) }
        Box(
            Modifier.fillMaxWidth().weight(1f)
                .clip(RoundedCornerShape(32.dp))
                .background(palette.surface)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { dragX = 0f; dragY = 0f },
                        onDragEnd = { dragX = 0f; dragY = 0f },
                        onDragCancel = { dragX = 0f; dragY = 0f }
                    ) { change, amount ->
                        change.consume()
                        dragX += amount.x
                        dragY += amount.y
                        val threshold = 42.dp.toPx()
                        if (kotlin.math.abs(dragX) >= kotlin.math.abs(dragY) && kotlin.math.abs(dragX) >= threshold) {
                            onKey(if (dragX > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                            dragX = 0f
                            dragY = 0f
                        } else if (kotlin.math.abs(dragY) >= threshold) {
                            onKey(if (dragY > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
                            dragX = 0f
                            dragY = 0f
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onKey(KeyEvent.KEYCODE_DPAD_CENTER) })
                },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(76.dp).clip(CircleShape).background(palette.accent), Alignment.Center) {
                Text("OK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PillBtn("Atrás", 112.dp, palette) { onKey(KeyEvent.KEYCODE_BACK) }
            PillBtn("Inicio", 112.dp, palette) { onKey(KeyEvent.KEYCODE_HOME) }
        }
    }
}

@Composable
private fun RemoteActionButton(
    label: String,
    glyph: String,
    palette: RemotePalette,
    emphasized: Boolean = false,
    onClick: () -> Unit
) {
    val sprite = when (glyph) {
        "↶" -> R.drawable.ic_back
        "⌂" -> R.drawable.ic_home
        "🎙" -> R.drawable.ic_microphone
        "⇥" -> R.drawable.ic_input
        "⚙" -> R.drawable.ic_settings
        else -> null
    }
    Column(
        Modifier.width(66.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (sprite != null) {
        Image(
            painterResource(sprite),
            contentDescription = label,
            modifier = Modifier.size(if (emphasized) 70.dp else 64.dp)
        )
        } else {
        Box(
            Modifier.size(if (emphasized) 64.dp else 56.dp)
                .clip(if (emphasized) CircleShape else RoundedCornerShape(16.dp))
                .background(palette.surface)
                .border(
                    1.dp,
                    if (emphasized) palette.accent else palette.secondary.copy(alpha = 0.3f),
                    if (emphasized) CircleShape else RoundedCornerShape(16.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(glyph, color = if (emphasized) palette.accent else palette.foreground, fontSize = 25.sp)
        }
        }
        Text(label, color = palette.secondary, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun ShortcutTile(shortcut: RemoteShortcut, palette: RemotePalette, onClick: () -> Unit) {
    val brand = when (shortcut.id) {
        "youtube" -> R.drawable.ic_youtube
        "disney" -> R.drawable.ic_disney
        "prime" -> R.drawable.ic_prime_video
        "spotify" -> R.drawable.ic_spotify
        else -> null
    }
    Surface(
        modifier = Modifier.width(80.dp).height(72.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.secondary.copy(alpha = 0.3f)),
        shadowElevation = 4.dp
    ) {
        if (brand != null) {
            Image(painterResource(brand), contentDescription = shortcut.label, modifier = Modifier.fillMaxSize().padding(3.dp))
        } else {
            Text(shortcut.label, color = palette.foreground, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun LayoutEditor(vm: RemoteViewModel, onBack: () -> Unit) {
    val palette = LocalRemotePalette.current
    Column(
        Modifier.fillMaxSize().background(palette.background).systemBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Volver") }
            Text("Organizar controles", color = palette.foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text("Mantén y arrastra cada icono para cambiar el orden del control.", color = palette.secondary)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.visibleSections, key = { it.id }) { section ->
                var dragDistance by remember(section.id) { mutableFloatStateOf(0f) }
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.surface)
                        .pointerInput(section.id) {
                            detectDragGestures(
                                onDragEnd = { dragDistance = 0f },
                                onDragCancel = { dragDistance = 0f }
                            ) { change, amount ->
                                change.consume()
                                dragDistance += amount.y
                                val threshold = 64.dp.toPx()
                                if (dragDistance > threshold) {
                                    vm.moveSection(section, 1)
                                    dragDistance -= threshold
                                } else if (dragDistance < -threshold) {
                                    vm.moveSection(section, -1)
                                    dragDistance += threshold
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(sectionGlyph(section.id), color = palette.accent, fontSize = 24.sp)
                    Spacer(Modifier.width(16.dp))
                    Text(section.title, color = palette.foreground, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.Menu, contentDescription = "Arrastrar", tint = palette.secondary)
                    Spacer(Modifier.width(10.dp))
                    TextButton(onClick = { vm.toggleSection(section) }) { Text("Ocultar") }
                }
            }
            val hiddenSections = vm.allSections.filter { section -> vm.visibleSections.none { it.id == section.id } }
            if (hiddenSections.isNotEmpty()) {
                item {
                    Text("Ocultos", color = palette.secondary, modifier = Modifier.padding(top = 12.dp))
                }
                items(hiddenSections, key = { "hidden-${it.id}" }) { section ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.surface).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(sectionGlyph(section.id), color = palette.secondary, fontSize = 22.sp)
                        Spacer(Modifier.width(16.dp))
                        Text(section.title, color = palette.foreground, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.toggleSection(section) }) { Text("Añadir") }
                    }
                }
            }
        }
    }
}

private fun sectionGlyph(id: String): String = when (id) {
    "navigation" -> "⌖"
    "system" -> "⌂"
    "volume" -> "◖"
    "media" -> "⏸"
    "shortcuts" -> "★"
    else -> "⌨"
}

@Composable
fun DPad(palette: RemotePalette, onKey: (Int) -> Unit) {
    Box(
        Modifier.size(260.dp).clip(CircleShape).background(palette.surface.copy(alpha = 0.88f))
            .border(2.dp, palette.secondary.copy(alpha = 0.3f), CircleShape),
        Alignment.Center
    ) {
        SpriteArrow(R.drawable.ic_dpad_up, Alignment.TopCenter, 132.dp, 100.dp, onKey = { onKey(KeyEvent.KEYCODE_DPAD_UP) })
        SpriteArrow(R.drawable.ic_dpad_down, Alignment.BottomCenter, 132.dp, 92.dp, onKey = { onKey(KeyEvent.KEYCODE_DPAD_DOWN) })
        SpriteArrow(R.drawable.ic_dpad_left, Alignment.CenterStart, 88.dp, 156.dp, onKey = { onKey(KeyEvent.KEYCODE_DPAD_LEFT) })
        SpriteArrow(R.drawable.ic_dpad_right, Alignment.CenterEnd, 88.dp, 156.dp, onKey = { onKey(KeyEvent.KEYCODE_DPAD_RIGHT) })
        Box(
            Modifier.size(98.dp).clickable { onKey(KeyEvent.KEYCODE_DPAD_CENTER) },
            Alignment.Center
        ) {
            Image(
                painterResource(R.drawable.ic_dpad_ok),
                "Aceptar",
                Modifier.fillMaxSize().clip(CircleShape)
            )
        }
    }
}

@Composable
fun BoxScope.SpriteArrow(
    sprite: Int,
    alignment: Alignment,
    width: Dp,
    height: Dp,
    onKey: () -> Unit
) {
    Image(
        painterResource(sprite),
        contentDescription = null,
        modifier = Modifier.align(alignment).size(width, height).clickable(onClick = onKey)
    )
}

@Composable
private fun SpriteButton(sprite: Int, size: Dp, description: String, onClick: () -> Unit) {
    Image(
        painterResource(sprite),
        contentDescription = description,
        modifier = Modifier.size(size).clickable(onClick = onClick)
    )
}

@Composable
fun RoundBtn(label: String, size: Dp, palette: RemotePalette, color: Color = palette.surface, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color)
            .border(1.dp, palette.secondary.copy(alpha = 0.32f), CircleShape)
            .clickable(onClick = onClick),
        Alignment.Center
    ) {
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
        Modifier.width(76.dp).height(190.dp).clip(RoundedCornerShape(38.dp))
            .background(palette.surface)
            .border(1.dp, palette.secondary.copy(alpha = 0.32f), RoundedCornerShape(38.dp)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SpriteButton(R.drawable.ic_volume_up, 70.dp, "Subir volumen", up)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("◖", color = palette.secondary, fontSize = 14.sp)
            Text(label, color = palette.secondary, fontSize = 10.sp)
        }
        SpriteButton(R.drawable.ic_volume_down, 70.dp, "Bajar volumen", down)
    }
}
