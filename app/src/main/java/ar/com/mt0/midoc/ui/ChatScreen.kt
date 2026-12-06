package ar.com.mt0.midoc.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import ar.com.mt0.midoc.BuildConfig
import ar.com.mt0.midoc.ChatHistoryStore
import ar.com.mt0.midoc.ChatViewModel
import ar.com.mt0.midoc.EasterEgg
import ar.com.mt0.midoc.R
import ar.com.mt0.midoc.llm.GemmaEngine
import ar.com.mt0.midoc.texto
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, acercaInicial: Boolean = false) {
    val state by vm.state.collectAsState()
    val messages by vm.messages.collectAsState()
    val busy by vm.busy.collectAsState()
    val chats by vm.chats.collectAsState()
    val currentTitle by vm.currentTitle.collectAsState()
    val models by vm.models.collectAsState()
    val selectedModel by vm.selectedModel.collectAsState()
    val useCpu by vm.useCpu.collectAsState()
    val estadoMotor by vm.status.collectAsState()
    val status = estadoMotor?.texto() ?: ""
    val avisoAceptado by vm.avisoAceptado.collectAsState()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var chatToDelete by remember { mutableStateOf<ChatHistoryStore.ChatRow?>(null) }
    var chatToExport by remember { mutableStateOf<ChatHistoryStore.ChatRow?>(null) }
    var mostrarAcerca by rememberSaveable { mutableStateOf(acercaInicial) }
    var mostrarAviso by rememberSaveable { mutableStateOf(false) }
    var mostrarIdioma by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.avisos.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    // Pantalla encendida mientras responde: con la pantalla apagada Android congela la app y la generación se frena
    // entera (2026-12-05: el vigilante cortaba la respuesta al desbloquear). Sin tocar la configuración del teléfono.
    val vista = LocalView.current
    DisposableEffect(busy) {
        vista.keepScreenOn = busy
        onDispose { vista.keepScreenOn = false }
    }

    // Toques en el título: uno abre "Acerca de" (tras una pausa corta, por si vienen más); seis seguidos abren el
    // huevo de pascua, como en el resto de las apps MT.
    var toques by remember { mutableIntStateOf(0) }
    var ultimoToque by remember { mutableLongStateOf(0L) }
    var acercaPendiente by remember { mutableStateOf<Job?>(null) }
    fun toqueTitulo() {
        val ahora = SystemClock.elapsedRealtime()
        if (ahora - ultimoToque > EasterEgg.VENTANA_MS) toques = 0
        ultimoToque = ahora
        toques++
        acercaPendiente?.cancel()
        if (toques >= EasterEgg.TOQUES) {
            toques = 0
            EasterEgg.mostrar(context)
        } else {
            acercaPendiente = scope.launch {
                delay(550)
                mostrarAcerca = true
            }
        }
    }

    // Con el menú abierto, «atrás» lo cierra (sin esto cerraba la app).
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.widthIn(max = 320.dp)) {
                Column(Modifier.fillMaxHeight().padding(14.dp)) {
                    Row(
                        Modifier.padding(start = 6.dp, top = 6.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LogoMiDoc(30.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.conversaciones), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalButton(
                        onClick = {
                            vm.newChat()
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.nueva_consulta))
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(Modifier.weight(1f)) {
                        items(chats, key = { it.id }) { c ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        vm.openChat(c.id)
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        formatDate(c.updated, LocalConfiguration.current.locales[0]),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { chatToExport = c }) {
                                    Icon(Icons.Default.Share, contentDescription = stringResource(R.string.exportar),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
                                }
                                IconButton(onClick = { chatToDelete = c }) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.borrar),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    SeccionModelo(vm, models, selectedModel, useCpu, status) { scope.launch { drawerState.close() } }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    TextButton(onClick = { mostrarAviso = true; scope.launch { drawerState.close() } }) {
                        Icon(Iconos.HealthAndSafety, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.aviso_medico))
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        TextButton(onClick = { mostrarIdioma = true; scope.launch { drawerState.close() } }) {
                            Icon(Iconos.Idioma, contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.idioma))
                        }
                    }
                    TextButton(onClick = { mostrarAcerca = true; scope.launch { drawerState.close() } }) {
                        Icon(Icons.Outlined.Info, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.acerca_de))
                    }
                }
            }
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.conversaciones))
                        }
                    },
                    title = {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { toqueTitulo() }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LogoMiDoc(36.dp)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("MiDoc", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                currentTitle?.let { t ->
                                    Text(t, style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.newChat() }, enabled = !busy) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.nueva_consulta))
                        }
                    },
                )
            },
        ) { pad ->
            // padding del Scaffold + consumo de esos insets + imePadding (de ../IA): la entrada sube exactamente
            // con el teclado, sin taparse ni dejar hueco doble.
            Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
                when (val s = state) {
                    is ChatViewModel.UiState.Missing -> FaltaModelo(vm, s.files)
                    is ChatViewModel.UiState.Loading -> CenteredInfo(s.stage.texto(), spinner = true)
                    is ChatViewModel.UiState.Failed -> CenteredInfo("⚠️ ${s.message}", spinner = false)
                    ChatViewModel.UiState.Ready -> ChatArea(vm, messages, busy)
                }
            }
        }
    }

    if (!avisoAceptado) {
        DialogoAviso(primeraVez = true) { vm.aceptarAviso() }
    } else if (mostrarAviso) {
        DialogoAviso(primeraVez = false) { mostrarAviso = false }
    }

    if (mostrarIdioma && Build.VERSION.SDK_INT >= 33) {
        DialogoIdioma { mostrarIdioma = false }
    }

    if (mostrarAcerca) {
        DialogoAcerca(
            version = BuildConfig.VERSION_NAME,
            estado = status.ifEmpty { stringResource(R.string.cargando_el_modelo) },
            memoria = vm.memoriaChat(),
            conversaciones = chats.size,
        ) { mostrarAcerca = false }
    }

    chatToExport?.let { c ->
        AlertDialog(
            onDismissRequest = { chatToExport = null },
            title = { Text(stringResource(R.string.exportar_conversacion)) },
            text = { Text(stringResource(R.string.exportar_texto, c.title)) },
            confirmButton = {
                TextButton(onClick = {
                    chatToExport = null
                    scope.launch { doExport(context, vm, c.id, docx = false) }
                }) { Text("PDF") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        chatToExport = null
                        scope.launch { doExport(context, vm, c.id, docx = true) }
                    }) { Text("Word") }
                    TextButton(onClick = { chatToExport = null }) { Text(stringResource(R.string.cancelar)) }
                }
            },
        )
    }

    chatToDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { chatToDelete = null },
            title = { Text(stringResource(R.string.borrar_conversacion)) },
            text = { Text(stringResource(R.string.borrar_texto, c.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteChat(c.id)
                    chatToDelete = null
                }) { Text(stringResource(R.string.borrar)) }
            },
            dismissButton = { TextButton(onClick = { chatToDelete = null }) { Text(stringResource(R.string.cancelar)) } },
        )
    }
}

@Composable
private fun SeccionModelo(
    vm: ChatViewModel,
    models: List<String>,
    selectedModel: String,
    useCpu: Boolean,
    status: String,
    cerrar: () -> Unit,
) {
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importModel(it) }
    }
    Text(
        stringResource(R.string.seccion_modelo),
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 4.dp),
    )
    models.forEach { name ->
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { vm.switchModel(name); cerrar() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(ChatViewModel.prettyModelName(name), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (name == selectedModel) {
                Icon(Icons.Default.Check, contentDescription = stringResource(R.string.activo), tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.acelerador), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f))
        listOf(false to "GPU", true to "CPU").forEach { (cpu, label) ->
            val sel = useCpu == cpu
            Surface(
                onClick = { vm.switchBackend(cpu); cerrar() },
                shape = RoundedCornerShape(10.dp),
                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp),
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
    if (useCpu) {
        Text(stringResource(R.string.cpu_sin_imagenes), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(horizontal = 10.dp))
    }
    if (status.isNotEmpty()) {
        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
    }
    TextButton(onClick = { importLauncher.launch(arrayOf("*/*")); cerrar() }, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Icon(Icons.Default.Add, contentDescription = null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.importar_modelo), style = MaterialTheme.typography.labelMedium)
    }
}

/** "5 dic. · 17:30", "Dec 5 · 5:30 PM": fecha corta y hora con el formato del idioma y la región. */
private fun formatDate(ts: Long, loc: Locale): String {
    val fecha = SimpleDateFormat(DateFormat.getBestDateTimePattern(loc, "dMMM"), loc).format(Date(ts))
    val hora = SimpleDateFormat(DateFormat.getBestDateTimePattern(loc, "jmm"), loc).format(Date(ts))
    return "$fecha · $hora"
}

/**
 * Deja el FINAL del último mensaje pegado al fondo (de ../IA). Con mensajes más altos que la pantalla,
 * scrollToItem(i, offset) no sirve: hay que medir el ítem y desplazar la diferencia exacta.
 */
private suspend fun LazyListState.stickToBottom(lastIndex: Int) {
    if (lastIndex < 0) return
    if (layoutInfo.visibleItemsInfo.none { it.index == lastIndex }) scrollToItem(lastIndex)
    repeat(2) {
        val li = layoutInfo
        val item = li.visibleItemsInfo.lastOrNull { it.index == lastIndex } ?: return
        val delta = (item.offset + item.size) - (li.viewportEndOffset - li.afterContentPadding)
        if (delta <= 0) return
        scrollBy(delta.toFloat())
    }
}

private suspend fun doExport(context: Context, vm: ChatViewModel, id: Long, docx: Boolean) {
    val r = vm.exportChat(id, docx)
    if (r == null) {
        Toast.makeText(context, context.getString(R.string.no_se_pudo_exportar), Toast.LENGTH_SHORT).show()
        return
    }
    Toast.makeText(context, context.getString(R.string.guardado_en_descargas, r.fileName), Toast.LENGTH_LONG).show()
    val send = Intent(Intent.ACTION_SEND).apply {
        type = r.mime
        putExtra(Intent.EXTRA_STREAM, r.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.compartir_archivo, r.fileName)))
}

@Composable
private fun CenteredInfo(text: String, spinner: Boolean) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (spinner) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(20.dp))
                } else {
                    LogoMiDoc(56.dp)
                    Spacer(Modifier.height(16.dp))
                }
                Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun FaltaModelo(vm: ChatViewModel, files: List<String>) {
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importModel(it) }
    }
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoMiDoc(72.dp)
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.falta_modelo), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.falta_modelo_texto),
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        files.forEach {
            Text("files/$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(18.dp))
        FilledTonalButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.importar_desde_descargas))
        }
    }
}

@Composable
private fun ChatArea(vm: ChatViewModel, messages: List<ChatViewModel.ChatMsg>, busy: Boolean) {
    val listState = rememberLazyListState()
    var followBottom by remember { mutableStateOf(true) }
    var visor by remember { mutableStateOf<String?>(null) }
    var input by rememberSaveable { mutableStateOf("") }

    // Seguir el streaming solo si el usuario está en el fondo: un arrastre suyo desengancha el seguimiento;
    // volver al fondo lo reengancha (de ../IA).
    LaunchedEffect(listState) {
        launch {
            listState.interactionSource.interactions.collect { i -> if (i is DragInteraction.Start) followBottom = false }
        }
        launch {
            snapshotFlow { !listState.canScrollForward && !listState.isScrollInProgress }
                .collect { atBottom -> if (atBottom) followBottom = true }
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            followBottom = true
            listState.stickToBottom(messages.size - 1)
        }
    }
    val ultimo = messages.lastOrNull()
    LaunchedEffect(ultimo?.text?.length, ultimo?.thought?.length, ultimo?.done) {
        if (followBottom && messages.isNotEmpty()) listState.stickToBottom(messages.size - 1)
    }

    Column(Modifier.fillMaxSize()) {
        if (messages.isEmpty()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                LogoMiDoc(84.dp)
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.vacio),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(18.dp))
                stringArrayResource(R.array.sugerencias).forEach { s ->
                    SuggestionChip(
                        onClick = { input = s },
                        label = { Text(s, style = MaterialTheme.typography.bodySmall) },
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(messages, key = { it.id }) { m ->
                    MessageBubble(m) { visor = it }
                }
            }
        }
        val chatConImagenes = messages.any { it.images.isNotEmpty() }
        BarraEntrada(vm, busy, input, chatConImagenes, onInput = { input = it }) { visor = it }
    }

    visor?.let { VisorImagen(it) { visor = null } }
}

@Composable
private fun BarraEntrada(
    vm: ChatViewModel,
    busy: Boolean,
    input: String,
    chatConImagenes: Boolean,
    onInput: (String) -> Unit,
    onVer: (String) -> Unit,
) {
    val adjuntos by vm.adjuntos.collectAsState()
    val importando by vm.importando.collectAsState()
    val razonar by vm.razonarTexto.collectAsState()
    val visionOk by vm.visionOk.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var fotoPendiente by rememberSaveable { mutableStateOf<Uri?>(null) }

    val galeria = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(GemmaEngine.MAX_IMAGES_POR_MENSAJE)
    ) { uris -> vm.adjuntar(uris) }
    val camara = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        fotoPendiente?.let { vm.fotoTomada(it, ok) }
        fotoPendiente = null
    }

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        if (adjuntos.isNotEmpty() || importando) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                adjuntos.forEach { a ->
                    Box(Modifier.padding(end = 10.dp)) {
                        Miniatura(a, 72.dp) { onVer(a) }
                        Surface(
                            onClick = { vm.quitarAdjunto(a) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.inverseSurface,
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                            modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(22.dp),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.quitar), modifier = Modifier.padding(3.dp))
                        }
                    }
                }
                if (importando) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        }
        // zIndex: los toques se prueban primero acá. Desde Compose 1.7 el TextField de abajo agranda su zona táctil
        // 40 dp hacia arriba y 10 dp a los costados (escritura con lápiz) y, como se declara después, se quedaba con
        // los toques sobre la parte derecha del chip: solo respondía la lamparita (S25, 2026-12-05).
        Row(
            Modifier.fillMaxWidth().zIndex(1f).padding(start = 12.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Con imágenes (adjuntas o ya en el chat) razona siempre: el chip queda prendido y trabado.
            val conImagen = adjuntos.isNotEmpty() || chatConImagenes
            FilterChip(
                selected = razonar || conImagen,
                onClick = { if (!conImagen) vm.setRazonarTexto(!razonar) },
                label = { Text(stringResource(R.string.razonar), style = MaterialTheme.typography.labelMedium) },
                leadingIcon = { Icon(Iconos.Lightbulb, contentDescription = null, Modifier.size(18.dp)) },
                trailingIcon = if (conImagen) {
                    { Icon(Icons.Default.Lock, contentDescription = stringResource(R.string.razona_siempre), Modifier.size(14.dp)) }
                } else null,
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.puede_equivocarse),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 8.dp),
                maxLines = 2,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.zIndex(1f)) {   // por lo mismo: el borde derecho del botón quedaba bajo la zona del TextField
                IconButton(
                    onClick = { menu = true },
                    enabled = visionOk && adjuntos.size < GemmaEngine.MAX_IMAGES_POR_MENSAJE,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(Iconos.AddPhotoAlternate, contentDescription = stringResource(R.string.adjuntar_imagen))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.galeria)) },
                        leadingIcon = { Icon(Iconos.PhotoLibrary, contentDescription = null) },
                        onClick = {
                            menu = false
                            galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.camara)) },
                        leadingIcon = { Icon(Iconos.PhotoCamera, contentDescription = null) },
                        onClick = {
                            menu = false
                            val u = vm.nuevaFotoUri()
                            fotoPendiente = u
                            camara.launch(u)
                        },
                    )
                }
            }
            TextField(
                value = input,
                onValueChange = onInput,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(stringResource(if (adjuntos.isNotEmpty()) R.string.preguntar_imagen else R.string.escribir_consulta))
                },
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                maxLines = 5,
            )
            Spacer(Modifier.width(8.dp))
            if (busy) {
                FilledIconButton(
                    onClick = { vm.stop() },
                    modifier = Modifier.size(52.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                ) {
                    Icon(Iconos.Stop, contentDescription = stringResource(R.string.detener))
                }
            } else {
                FilledIconButton(
                    onClick = {
                        vm.ask(input)
                        onInput("")
                    },
                    enabled = input.isNotBlank() || adjuntos.isNotEmpty(),
                    modifier = Modifier.size(52.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.enviar))
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: ChatViewModel.ChatMsg, onVer: (String) -> Unit) {
    val isUser = m.fromUser
    val shape = if (isUser) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp)
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            shape = shape,
            modifier = if (isUser) Modifier.widthIn(max = 320.dp) else Modifier.fillMaxWidth(),
        ) {
            if (isUser) {
                BurbujaUsuario(m, onVer)
                return@Surface
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                val escribiendo = !m.done && m.text.isEmpty()
                if (m.thought.isNotEmpty()) {
                    Razonamiento(m.thought, activo = escribiendo)
                    if (m.text.isNotEmpty() || m.done) Spacer(Modifier.height(8.dp))
                } else if (escribiendo) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(if (m.conImagen) R.string.analizando_imagen else R.string.pensando),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (m.text.isNotEmpty()) {
                    SelectionContainer { MarkdownText(m.text) }
                }
                m.nota?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                if (m.done && m.text.isNotEmpty()) {
                    if (m.conImagen) {
                        Spacer(Modifier.height(10.dp))
                        AvisoImagen()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        CopiarBoton(m.text)
                    }
                }
            }
        }
    }
}

/**
 * Burbuja del usuario: las imágenes van adentro, arriba, y la pregunta debajo, en la misma burbuja (antes las
 * imágenes iban sueltas encima y parecían otra consulta). Una imagen con su proporción; dos, lado a lado.
 */
@Composable
private fun BurbujaUsuario(m: ChatViewModel.ChatMsg, onVer: (String) -> Unit) {
    if (m.images.isEmpty()) {
        Text(m.text, style = MaterialTheme.typography.bodyLarge.copy(textDirection = direccionTexto(m.text)),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
        return
    }
    Column(Modifier.padding(5.dp)) {
        if (m.images.size == 1) {
            val n = m.images[0]
            Miniatura(n, 180.dp) { onVer(n) }
        } else {
            Row(Modifier.width(296.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                m.images.forEach { n -> Miniatura(n, 130.dp, Modifier.weight(1f)) { onVer(n) } }
            }
        }
        if (m.text.isNotEmpty()) {
            Text(
                m.text,
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = direccionTexto(m.text)),
                modifier = Modifier.padding(start = 9.dp, end = 9.dp, top = 7.dp, bottom = 5.dp),
            )
        }
    }
}

/** Razonamiento plegable: mientras razona muestra lo último que va pensando; al tocarlo se abre entero. */
@Composable
private fun Razonamiento(thought: String, activo: Boolean) {
    var abierto by rememberSaveable { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { abierto = !abierto },
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (activo) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                } else {
                    Icon(Iconos.Lightbulb, contentDescription = null, Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                val palabras = remember(thought.length / 50) { thought.split(Regex("\\s+")).count { it.isNotEmpty() } }
                Text(
                    pluralStringResource(
                        if (activo) R.plurals.razonando_palabras else R.plurals.razonamiento_palabras, palabras, palabras,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (abierto) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = stringResource(if (abierto) R.string.plegar else R.string.ver_razonamiento),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (abierto) {
                Spacer(Modifier.height(6.dp))
                SelectionContainer {
                    // El razonamiento llega en inglés: con la app en árabe tiene que ir igual de izquierda a derecha.
                    Text(thought.trim(), style = MaterialTheme.typography.bodySmall.copy(textDirection = direccionTexto(thought)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (activo) {
                val cola = remember(thought.length / 24) {
                    val t = thought.trimEnd().replace(Regex("\\s+"), " ")
                    if (t.length <= 150) t else "…" + t.takeLast(150).substringAfter(' ')
                }
                Spacer(Modifier.height(4.dp))
                Text(cola, style = MaterialTheme.typography.bodySmall.copy(textDirection = direccionTexto(cola)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.se_pausa), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun AvisoImagen() {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f), shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Iconos.WarningAmber, contentDescription = null, Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.aviso_imagen),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
private fun CopiarBoton(text: String) {
    val ctx = LocalContext.current
    IconButton(
        onClick = {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("MiDoc", markdownPlano(text)))
        },
        modifier = Modifier.size(34.dp),
    ) {
        Icon(Iconos.ContentCopy, contentDescription = stringResource(R.string.copiar), Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Idiomas de la interfaz (los de res/xml/locales_config.xml), cada uno escrito en su idioma. */
private val IDIOMAS = listOf(
    "en" to "English", "es" to "Español", "pt" to "Português", "fr" to "Français", "de" to "Deutsch",
    "it" to "Italiano", "ru" to "Русский", "zh-CN" to "简体中文", "ja" to "日本語", "ar" to "العربية", "hi" to "हिन्दी",
)

/**
 * Idioma de la app: el mismo ajuste que "Idioma de la app" en la configuración de Android 13 o más (LocaleManager,
 * sin AppCompat). Android recrea la pantalla; el ViewModel y el modelo cargado siguen, y la próxima pregunta va con
 * los prompts del idioma nuevo.
 */
@RequiresApi(33)
@Composable
private fun DialogoIdioma(onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    val lm = remember { ctx.getSystemService(LocaleManager::class.java) }
    val actual = remember { lm.applicationLocales.toLanguageTags() }
    val opciones = listOf("" to stringResource(R.string.idioma_del_sistema)) + IDIOMAS
    AlertDialog(
        onDismissRequest = onCerrar,
        icon = { Icon(Iconos.Idioma, contentDescription = null) },
        title = { Text(stringResource(R.string.idioma)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                opciones.forEach { (tag, nombre) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onCerrar()
                                if (tag != actual) lm.applicationLocales = LocaleList.forLanguageTags(tag)
                            }
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = tag == actual, onClick = null, modifier = Modifier.padding(12.dp))
                        Text(nombre, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancelar)) } },
    )
}
