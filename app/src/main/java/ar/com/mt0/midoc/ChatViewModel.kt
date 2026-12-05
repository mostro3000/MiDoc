package ar.com.mt0.midoc

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ar.com.mt0.midoc.llm.GemmaEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    sealed interface UiState {
        data class Missing(val files: List<String>) : UiState
        data class Loading(val stage: String) : UiState
        data object Ready : UiState
        data class Failed(val message: String) : UiState
    }

    data class ChatMsg(
        val id: Long,
        val fromUser: Boolean,
        val text: String,
        /** Razonamiento del modelo (canal "thought"), en inglés: se muestra plegado. */
        val thought: String = "",
        /** Imágenes del mensaje del usuario (nombres en files/imagenes/). */
        val images: List<String> = emptyList(),
        val done: Boolean = true,
        /** Respuesta a un mensaje con imagen: lleva el aviso de que un "normal" no descarta nada. */
        val conImagen: Boolean = false,
        /** Aviso de la app sobre esta respuesta (conversación rehecha, espera, error). */
        val nota: String? = null,
    )

    private val _state = MutableStateFlow<UiState>(UiState.Loading("Preparando…"))
    val state: StateFlow<UiState> = _state

    private val _messages = MutableStateFlow<List<ChatMsg>>(emptyList())
    val messages: StateFlow<List<ChatMsg>> = _messages

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _chats = MutableStateFlow<List<ChatHistoryStore.ChatRow>>(emptyList())
    val chats: StateFlow<List<ChatHistoryStore.ChatRow>> = _chats

    private val _currentTitle = MutableStateFlow<String?>(null)
    val currentTitle: StateFlow<String?> = _currentTitle

    private val _models = MutableStateFlow<List<String>>(emptyList())
    val models: StateFlow<List<String>> = _models

    private val _selectedModel = MutableStateFlow("")
    val selectedModel: StateFlow<String> = _selectedModel

    private val _useCpu = MutableStateFlow(false)
    val useCpu: StateFlow<Boolean> = _useCpu

    /** Imágenes listas para el próximo mensaje. */
    private val _adjuntos = MutableStateFlow<List<String>>(emptyList())
    val adjuntos: StateFlow<List<String>> = _adjuntos

    private val _importando = MutableStateFlow(false)
    val importando: StateFlow<Boolean> = _importando

    /** Razonar también en los mensajes de solo texto (con imágenes razona siempre). */
    private val _razonarTexto = MutableStateFlow(false)
    val razonarTexto: StateFlow<Boolean> = _razonarTexto

    private val _visionOk = MutableStateFlow(true)
    val visionOk: StateFlow<Boolean> = _visionOk

    private val _avisoAceptado = MutableStateFlow(true)
    val avisoAceptado: StateFlow<Boolean> = _avisoAceptado

    /** Mensajes cortos para un Toast. */
    private val _avisos = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val avisos: SharedFlow<String> = _avisos

    private val genMutex = Mutex()
    private val prefs by lazy { getApplication<Application>().getSharedPreferences("midoc", Context.MODE_PRIVATE) }

    private lateinit var engine: GemmaEngine
    private lateinit var history: ChatHistoryStore
    private var currentChatId: Long? = null
    private var nextId = 1L
    private var genJob: Job? = null

    private val ctx: Application get() = getApplication()
    private fun modelFile(name: String) = File(File(ctx.filesDir, "models"), name)

    init {
        _razonarTexto.value = prefs.getBoolean("razonar_texto", false)
        _avisoAceptado.value = prefs.getBoolean("aviso_ok", false)
        viewModelScope.launch(Dispatchers.Default) { loadAll() }
    }

    private suspend fun loadAll() {
        history = ChatHistoryStore(ctx)
        refreshChats()
        limpiarHuerfanas()

        val available = modelFiles()
        _models.value = available
        if (available.isEmpty()) {
            _state.value = UiState.Missing(listOf("models/$MEDGEMMA_FILE"))
            return
        }
        try {
            // Si la sesión anterior murió generando (SIGSEGV del native, como en ../IA con prompts largos), a la
            // SEGUNDA muerte seguida se achica la memoria del chat. Cerrar la app a mano mientras responde es normal
            // y no debe degradar nada.
            var nota = ""
            if (prefs.getBoolean("generating", false)) {
                val strikes = prefs.getInt("gen_crashes", 0) + 1
                if (strikes >= 2) {
                    val lim = (prefs.getInt("ctx_limit", DEFAULT_CTX) * 3 / 4).coerceAtLeast(MIN_CTX)
                    prefs.edit().putInt("ctx_limit", lim).putInt("gen_crashes", 0).commit()
                    nota = " · memoria del chat reducida"
                    Log.w(TAG, "2 muertes generando; tope de contexto → $lim tokens")
                } else {
                    prefs.edit().putInt("gen_crashes", strikes).commit()
                }
                prefs.edit().putBoolean("generating", false).commit()
            }

            val chosen0 = prefs.getString("model", null)?.takeIf { it in available }
                ?: PREFERRED_MODELS.firstOrNull { it in available }
                ?: available.first()
            var cpu = prefs.getBoolean("use_cpu", false)
            // Anti-bucle de ../IA: si la carga dejó `model_loading` sin limpiar DOS veces, el modelo no entra (o
            // la GPU lo tira): se prueba otro modelo o, si es el único, la CPU (solo texto).
            val pending = prefs.getString("model_loading", null)
            val fails = if (pending == chosen0) prefs.getInt("load_fails", 0) + 1 else 0
            var chosen = chosen0
            if (fails >= 2) {
                if (available.size > 1) {
                    chosen = available.first { it != chosen0 }
                    nota += " · ⚠️ ${prettyModelName(chosen0)} no pudo cargar"
                } else if (!cpu) {
                    cpu = true
                    prefs.edit().putBoolean("use_cpu", true).commit()
                    nota += " · ⚠️ la GPU no cargó: CPU sin imágenes"
                }
                prefs.edit().putInt("load_fails", 0).commit()
            }
            _useCpu.value = cpu
            _selectedModel.value = chosen
            prefs.edit().putString("model_loading", chosen).putInt("load_fails", if (fails >= 2) 0 else fails).commit()

            var loadedWith: String? = null
            var lastError: Throwable? = null
            for (m in listOf(chosen) + available.filter { it != chosen }) {
                val g = GemmaEngine(ctx)
                try {
                    _state.value = UiState.Loading("Cargando ${prettyModelName(m)}…\nTarda unos segundos")
                    g.load(modelFile(m).absolutePath, preferCpu = cpu)
                    engine = g
                    loadedWith = m
                    break
                } catch (e: Throwable) {
                    Log.w(TAG, "no se pudo cargar $m: ${e.message}")
                    lastError = e
                    runCatching { g.close() }
                }
            }
            if (loadedWith == null) throw (lastError ?: IllegalStateException("Sin modelo utilizable"))
            if (loadedWith != chosen) nota += " · ⚠️ ${prettyModelName(chosen)} no es compatible"
            _selectedModel.value = loadedWith
            prefs.edit().putString("model", loadedWith).remove("model_loading").putInt("load_fails", 0).commit()

            engine.contextLimit = prefs.getInt("ctx_limit", DEFAULT_CTX)
            _visionOk.value = engine.visionOk
            _status.value = "${prettyModelName(loadedWith)} · ${engine.backendUsed} · 100 % local$nota"
            _state.value = UiState.Ready
            Log.i(TAG, "listo: ${_status.value} · visión=${engine.visionOk} · tope=${engine.contextLimit}")
            debugPendiente?.let { d -> debugPendiente = null; correrDebug(d) }
        } catch (e: Throwable) {
            Log.e(TAG, "error inicializando", e)
            _state.value = UiState.Failed(e.message ?: e.toString())
        }
    }

    /** Las imágenes que no son de ningún mensaje (adjuntos que no se mandaron) y las fotos temporales de la cámara. */
    private fun limpiarHuerfanas() {
        runCatching {
            val usadas = history.allImages()
            val viejo = System.currentTimeMillis() - 6 * 3600_000L
            ImagePrep.dir(ctx).listFiles()?.forEach { f ->
                if (f.name !in usadas && f.lastModified() < viejo) f.delete()
            }
            File(ctx.cacheDir, "camara").listFiles()?.forEach { f ->
                if (f.lastModified() < System.currentTimeMillis() - 3600_000L) f.delete()
            }
        }.onFailure { Log.w(TAG, "limpieza de imágenes", it) }
    }

    // ---------- Aviso médico y preferencias ----------

    fun aceptarAviso() {
        prefs.edit().putBoolean("aviso_ok", true).apply()
        _avisoAceptado.value = true
    }

    fun setRazonarTexto(on: Boolean) {
        prefs.edit().putBoolean("razonar_texto", on).apply()
        _razonarTexto.value = on
    }

    /** Tokens que ocupa la conversación actual en la memoria del modelo (para "Acerca de"). */
    fun memoriaChat(): Pair<Int, Int>? =
        if (::engine.isInitialized) engine.contextTokens to engine.contextLimit else null

    fun backend(): String = if (::engine.isInitialized) engine.backendUsed else "—"

    // ---------- Adjuntos ----------

    fun adjuntar(uris: List<Uri>, borrarDespues: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _importando.value = true
            try {
                var libres = GemmaEngine.MAX_IMAGES_POR_MENSAJE - _adjuntos.value.size
                var omitidas = 0
                for (u in uris) {
                    if (libres <= 0) { omitidas++; continue }
                    try {
                        val n = ImagePrep.importar(ctx, u)
                        _adjuntos.update { it + n }
                        libres--
                    } catch (e: Throwable) {
                        Log.w(TAG, "no se pudo abrir $u", e)
                        _avisos.tryEmit("No se pudo abrir la imagen")
                    } finally {
                        if (borrarDespues) runCatching { u.path?.let { File(ctx.cacheDir, "camara/" + File(it).name).delete() } }
                    }
                }
                if (omitidas > 0) {
                    _avisos.tryEmit("Hasta ${GemmaEngine.MAX_IMAGES_POR_MENSAJE} imágenes por mensaje")
                }
            } finally {
                _importando.value = false
            }
        }
    }

    fun quitarAdjunto(name: String) {
        _adjuntos.update { it - name }
        viewModelScope.launch(Dispatchers.IO) { ImagePrep.file(ctx, name).delete() }
    }

    /** URI para la foto de la cámara (intent TakePicture, sin permiso CAMERA). */
    fun nuevaFotoUri(): Uri {
        val dir = File(ctx.cacheDir, "camara").apply { mkdirs() }
        val f = File(dir, "foto_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.archivos", f)
    }

    fun fotoTomada(uri: Uri, ok: Boolean) {
        if (ok) adjuntar(listOf(uri), borrarDespues = true)
        else runCatching { uri.path?.let { File(ctx.cacheDir, "camara/" + File(it).name).delete() } }
    }

    // ---------- Chats ----------

    fun newChat() {
        if (_busy.value) return
        currentChatId = null
        _currentTitle.value = null
        _messages.value = emptyList()
    }

    fun openChat(id: Long) {
        if (_busy.value) return
        currentChatId = id
        _currentTitle.value = _chats.value.find { it.id == id }?.title
        _messages.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            val rows = history.loadMessages(id)
            // El aviso de lectura automática va en toda respuesta posterior a una imagen del chat.
            var huboImagen = false
            val loaded = rows.map { r ->
                if (r.fromUser && r.images.isNotEmpty()) huboImagen = true
                ChatMsg(nextId++, r.fromUser, r.text, r.thought, r.images, done = true, conImagen = !r.fromUser && huboImagen)
            }
            if (currentChatId == id) _messages.value = loaded
        }
    }

    fun deleteChat(id: Long) {
        if (currentChatId == id) {
            if (_busy.value) return
            currentChatId = null
            _currentTitle.value = null
            _messages.value = emptyList()
        }
        viewModelScope.launch(Dispatchers.IO) {
            // Privacidad: con el chat se van sus imágenes del disco.
            history.deleteChat(id).forEach { ImagePrep.file(ctx, it).delete() }
            if (::engine.isInitialized) engine.olvidar(id)
            refreshChats()
        }
    }

    private fun refreshChats() {
        _chats.value = history.listChats()
    }

    // ---------- Preguntar ----------

    fun ask(question: String) {
        val imgs = _adjuntos.value
        val q = question.trim()
        if (_busy.value || _state.value != UiState.Ready || (q.isEmpty() && imgs.isEmpty())) return
        if (imgs.isNotEmpty() && !engine.visionOk) {
            _avisos.tryEmit("Con el motor en CPU no se pueden analizar imágenes: pasá a GPU en el menú")
            return
        }
        val imagenesAntes = _messages.value.any { it.images.isNotEmpty() }
        // En un chat con imágenes razona siempre, también en las preguntas de seguimiento: el modo lo fija el primer
        // mensaje de la conversación y cambiarlo la rehace sin las imágenes (ver GemmaEngine.convThink).
        val think = imgs.isNotEmpty() || imagenesAntes || _razonarTexto.value
        // Pregunta de texto en un chat con imágenes: el modelo la recibe con una línea que la orienta (banco SG,
        // 2026-12-05). Sin ella, el razonamiento de «¿Qué estudios pedirías primero y por qué?» ignoró la pregunta,
        // reinterpretó el análisis desde cero, dio por normales la glucemia de 131, la HbA1c de 7,1 % y el LDL de 162
        // (al revés que su primera respuesta) y entró en bucle; con ella respondió bien. La burbuja y el historial
        // guardan la pregunta tal cual.
        val textoModelo = when {
            q.isEmpty() -> PROMPT_SOLO_IMAGEN
            imgs.isEmpty() && imagenesAntes -> GUIA_SEGUIMIENTO + q
            else -> q
        }
        _busy.value = true
        _adjuntos.value = emptyList()
        _messages.update { it + ChatMsg(nextId++, true, q, images = imgs) }
        val answerId = nextId++
        _messages.update { it + ChatMsg(answerId, false, "", done = false, conImagen = imgs.isNotEmpty() || imagenesAntes) }

        val sb = StringBuilder()
        val th = StringBuilder()
        var chatId: Long? = currentChatId

        genJob = viewModelScope.launch(Dispatchers.Default) {
            // Largo del texto ya revisado por los detectores de bucle (se revisa cada 40 chars nuevos).
            var revisadoTh = 0
            var revisadoSb = 0
            try {
                val titulo = q.ifEmpty { "Consulta con imagen" }.lineSequence().first().take(48)
                val cid = chatId ?: history.createChat(titulo).also {
                    currentChatId = it
                    _currentTitle.value = titulo
                    refreshChats()
                }
                chatId = cid
                history.addMessage(cid, true, q, images = imgs)
                if (engine.isTurnBusy) {
                    update(answerId) { it.copy(nota = "⏳ Terminando la respuesta anterior en segundo plano…") }
                }
                // Marca en disco: si el proceso muere acá (SIGSEGV del native), el próximo arranque lo detecta.
                prefs.edit().putBoolean("generating", true).commit()
                genMutex.withLock {
                    engine.ask(
                        chatKey = cid,
                        systemPrompt = SYSTEM_PROMPT,
                        historial = { historialPara(cid) },
                        text = textoModelo,
                        images = imgs.map { ImagePrep.file(ctx, it) },
                        think = think,
                    ).collect { d ->
                        when (d) {
                            is GemmaEngine.Delta.Razonamiento -> {
                                th.append(d.s)
                                // También por líneas: si el bucle sigue hasta el tope de razonamiento
                                // (GemmaEngine.THINK_BUDGET), el modelo responde, pero sobre un razonamiento roto
                                // (2026-12-05: «glucemia 131: normal», al revés que en su primera respuesta).
                                // Mejor sin respuesta y con el aviso.
                                if (th.length - revisadoTh >= 40) {
                                    revisadoTh = th.length
                                    if (looksLooping(th) || lineasRepetidas(th)) throw BucleDetectado()
                                }
                                update(answerId) { it.copy(thought = th.toString(), nota = null) }
                            }
                            is GemmaEngine.Delta.Texto -> {
                                sb.append(d.s)
                                if (sb.length - revisadoSb >= 40) {
                                    revisadoSb = sb.length
                                    if (looksLooping(sb) || lineasRepetidas(sb)) throw BucleDetectado()
                                }
                                update(answerId) { it.copy(text = sb.toString(), nota = null) }
                            }
                            is GemmaEngine.Delta.Reiniciada -> {
                                if (d.turnosDescartados > 0 || imagenesAntes) {
                                    _avisos.tryEmit(NOTA_REINICIO)
                                }
                            }
                        }
                    }
                }
                Log.i(TAG, "respuesta: ${sb.length} chars, razonamiento ${th.length} chars")
                // Razonó hasta gastar todo el tope y no escribió nada (2026-12-05: un seguimiento, 7 min).
                if (sb.isBlank()) engine.descartarConversacion()
                terminar(answerId, cid, sb.toString(), th.toString(), if (sb.isBlank()) NOTA_SIN_RESPUESTA else null)
            } catch (e: BucleDetectado) {
                Log.w(TAG, "bucle cortado: respuesta ${sb.length} chars, razonamiento ${th.length} chars")
                // El turno roto no queda en la memoria del modelo: el próximo la rehace sin él (ver historialPara).
                engine.descartarConversacion()
                terminar(answerId, chatId, sb.toString(), th.toString(),
                    if (sb.isBlank()) NOTA_BUCLE_RAZONANDO else NOTA_RESPUESTA_CORTADA)
            } catch (e: CancellationException) {
                // Parada del usuario: lo generado queda como respuesta.
                terminar(answerId, chatId, sb.toString(), th.toString(), if (sb.isEmpty()) "Respuesta detenida." else null)
            } catch (e: Throwable) {
                Log.e(TAG, "error generando", e)
                terminar(answerId, chatId, sb.toString(), th.toString(), "⚠️ ${e.message ?: e}")
            } finally {
                prefs.edit().putBoolean("generating", false).putInt("gen_crashes", 0).commit()
                _busy.value = false
                genJob = null
            }
        }
    }

    private fun terminar(answerId: Long, chatId: Long?, text: String, thought: String, nota: String?) {
        update(answerId) { it.copy(text = text, thought = thought, done = true, nota = nota) }
        if (chatId == null) return
        val guardado = if (nota != null && text.isNotEmpty()) "$text\n\n$nota" else text.ifEmpty { nota ?: "" }
        runCatching {
            history.addMessage(chatId, false, guardado, thought)
            history.touchChat(chatId)
            refreshChats()
        }.onFailure { Log.e(TAG, "no se guardó la respuesta", it) }
    }

    fun stop() {
        genJob?.cancel()
    }

    /**
     * Historial del chat para rehacer la conversación del modelo: todo menos el último mensaje (el que se está
     * mandando). Las imágenes no se reenvían: el turno del usuario lo dice, para que el modelo no las dé por vistas.
     */
    private fun historialPara(cid: Long): List<GemmaEngine.Turno> {
        val turnos = ArrayList<GemmaEngine.Turno>()
        for (r in history.loadMessages(cid).dropLast(1)) {
            // Una respuesta fallida no vuelve al modelo como suya, ni la pregunta que la provocó: con su propio
            // bucle a la vista tiende a seguirlo (2026-12-05).
            if (fallida(r)) {
                if (turnos.lastOrNull()?.fromUser == true) turnos.removeAt(turnos.lastIndex)
                continue
            }
            val t = if (r.fromUser && r.images.isNotEmpty()) {
                "[${r.images.size} imagen(es) adjunta(s) antes; ya no están disponibles] " + r.text.ifEmpty { PROMPT_SOLO_IMAGEN }
            } else r.text
            turnos += GemmaEngine.Turno(r.fromUser, t)
        }
        return turnos
    }

    /**
     * Respuesta guardada que terminó mal: cortada por bucle, vacía, por el vigilante o detenida sin texto. Se
     * reconoce por la nota con que la guarda [terminar] (al final, tras una línea en blanco, o sola). Una respuesta
     * del modelo que empiece con ⚠️ no cuenta: solo las de una línea, que son nuestras notas de error.
     */
    private fun fallida(r: ChatHistoryStore.MessageRow): Boolean {
        if (r.fromUser) return false
        val t = r.text.trim()
        return t.isEmpty() || t == "Respuesta detenida." || t.substringAfterLast("\n\n") in NOTAS_DE_FALLA ||
            (t.startsWith("⚠️") && '\n' !in t)
    }

    private class BucleDetectado : Exception()

    /**
     * Detecta bucles exigiendo repetición CONSECUTIVA (de ../IA): un patrón de 1..12 chars sin corte en los últimos
     * 200, o el mismo bloque de 40..300 chars tres veces seguidas al final. Se evalúa cada 40 chars nuevos (antes,
     * solo si el largo caía justo en un múltiplo de 40, y con tokens de varios chars eso pasaba poco).
     */
    private fun looksLooping(sb: StringBuilder): Boolean {
        val n = sb.length
        if (n < 600) return false
        for (p in 1..12) {
            var i = n - p
            while (i - p >= n - 200 && regionEq(sb, i - p, n - p, p)) i -= p
            if (n - i >= 150) return true
        }
        for (len in 40..300) {
            if (n < len * 3) break
            if (regionEq(sb, n - 2 * len, n - len, len) && regionEq(sb, n - 3 * len, n - len, len)) return true
        }
        return false
    }

    /**
     * Bucle por líneas: la misma línea (20 letras o dígitos o más) cinco veces. El 2026-12-05 un razonamiento
     * repitió 16 veces la lista de valores de un análisis, con variaciones mínimas ("(Normal)" / "(Normal).") que ni
     * NoRepeatNgram(24) ni [looksLooping] ven: cada línea tiene menos de 24 tokens y las copias no van seguidas.
     */
    private fun lineasRepetidas(sb: CharSequence): Boolean {
        val cuenta = HashMap<String, Int>()
        for (linea in sb.lineSequence()) {
            val clave = buildString { for (ch in linea) if (ch.isLetterOrDigit()) append(ch.lowercaseChar()) }
            if (clave.length < 20) continue
            val veces = (cuenta[clave] ?: 0) + 1
            if (veces >= 5) return true
            cuenta[clave] = veces
        }
        return false
    }

    private fun regionEq(sb: StringBuilder, a: Int, b: Int, len: Int): Boolean {
        if (a < 0 || b < 0) return false
        for (i in 0 until len) if (sb[a + i] != sb[b + i]) return false
        return true
    }

    private fun update(id: Long, f: (ChatMsg) -> ChatMsg) {
        _messages.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    // ---------- Exportar ----------

    suspend fun exportChat(id: Long, docx: Boolean): ChatExporter.ExportResult? = withContext(Dispatchers.IO) {
        try {
            val chat = history.listChats().find { it.id == id } ?: return@withContext null
            ChatExporter.export(ctx, chat.title, history.loadMessages(id), docx)
        } catch (e: Exception) {
            Log.e(TAG, "error exportando", e)
            null
        }
    }

    // ---------- Modelo y acelerador (reinician el proceso, como en ../IA) ----------

    fun switchBackend(cpu: Boolean) {
        if (_busy.value || _state.value !is UiState.Ready || cpu == _useCpu.value) return
        prefs.edit().putBoolean("use_cpu", cpu).remove("model_loading").putInt("load_fails", 0).commit()
        _state.value = UiState.Loading("Cambiando a ${if (cpu) "CPU" else "GPU"}…\nLa app se reinicia sola")
        restartApp()
    }

    fun switchModel(fileName: String) {
        if (_busy.value || _state.value !is UiState.Ready || fileName == _selectedModel.value) return
        prefs.edit().putString("model", fileName).remove("model_loading").putInt("load_fails", 0).commit()
        _state.value = UiState.Loading("Cambiando a ${prettyModelName(fileName)}…\nLa app se reinicia sola")
        restartApp()
    }

    private fun restartApp() {
        viewModelScope.launch {
            kotlinx.coroutines.delay(500)
            val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (intent != null) ctx.startActivity(intent)
            Runtime.getRuntime().exit(0)
        }
    }

    /** Copia un .litertlm elegido con el selector de archivos a files/models/. */
    fun importModel(uri: Uri) {
        if (_busy.value) return
        val antes = _state.value
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = ctx.contentResolver
            var name = "modelo.litertlm"
            var size = -1L
            resolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni)
                    if (si >= 0) size = c.getLong(si)
                }
            }
            if (!name.endsWith(".litertlm")) {
                _avisos.tryEmit("Eso no es un modelo .litertlm")
                return@launch
            }
            val dst = modelFile(name)
            try {
                dst.parentFile?.mkdirs()
                var copied = 0L
                var lastPct = -1
                resolver.openInputStream(uri)!!.use { input ->
                    dst.outputStream().use { out ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            copied += n
                            if (size > 0) {
                                val pct = (copied * 100 / size).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    _state.value = UiState.Loading("Importando $name…\n$pct %")
                                }
                            }
                        }
                    }
                }
                if (size > 0 && copied != size) {
                    dst.delete()
                    _avisos.tryEmit("Copia incompleta: probá de nuevo")
                    _state.value = antes
                    return@launch
                }
                Log.i(TAG, "modelo importado: $name ($copied bytes)")
                if (antes is UiState.Missing || antes is UiState.Failed) {
                    _state.value = UiState.Loading("Modelo importado\nLa app se reinicia sola")
                    restartApp()
                } else {
                    _models.value = modelFiles()
                    _state.value = antes
                    _avisos.tryEmit("Modelo importado: elegilo en el menú")
                }
            } catch (e: Exception) {
                Log.e(TAG, "error importando modelo", e)
                dst.delete()
                _avisos.tryEmit("No se pudo importar el modelo")
                _state.value = antes
            }
        }
    }

    private fun modelFiles(): List<String> =
        File(ctx.filesDir, "models").listFiles { f -> f.name.endsWith(".litertlm") && !f.name.startsWith("embeddinggemma", true) }
            ?.map { it.name }?.sorted() ?: emptyList()

    // ---------- Depuración por adb (solo builds debug; ver MainActivity) ----------

    data class Debug(val adjuntar: List<String>, val preguntar: String?, val razonar: Boolean?, val chat: Long? = null)

    private var debugPendiente: Debug? = null

    fun debug(d: Debug) {
        if (_state.value == UiState.Ready) correrDebug(d) else debugPendiente = d
    }

    private fun correrDebug(d: Debug) {
        viewModelScope.launch(Dispatchers.IO) {
            d.razonar?.let { setRazonarTexto(it) }
            d.chat?.let { id ->
                withContext(Dispatchers.Main) { openChat(id) }
                var n = 0
                while (_messages.value.isEmpty() && n++ < 50) delay(100)
            }
            for (p in d.adjuntar) {
                runCatching { _adjuntos.update { it + ImagePrep.importar(ctx, Uri.fromFile(File(ctx.filesDir, p))) } }
                    .onFailure { Log.w(TAG, "debug: no se pudo adjuntar $p", it) }
            }
            d.preguntar?.let { q -> withContext(Dispatchers.Main) { ask(q) } }
        }
    }

    override fun onCleared() {
        if (::engine.isInitialized) engine.close()
    }

    companion object {
        private const val TAG = "MiDoc"
        const val MEDGEMMA_FILE = "medgemma-2-e4b-it.litertlm"
        private val PREFERRED_MODELS = listOf(MEDGEMMA_FILE)

        private const val DEFAULT_CTX = GemmaEngine.MAX_TOKENS - 256
        private const val MIN_CTX = 4096

        /**
         * El system prompt de scripts/prueba_vision/prompts.py (el que se probó en la fase 0), con la regla de la
         * imagen acotada a cuando hay una y el formato: Markdown con tablas y sin LaTeX (FP32 lo usó).
         */
        const val SYSTEM_PROMPT =
            "Sos un asistente médico para profesionales y estudiantes de ciencias de la salud. Respondé en español, " +
                "con registro profesional y claro, sin modismos. Cuando hay una imagen, basate en lo que muestra y en " +
                "la pregunta; si algo no se lee o no se puede afirmar, decilo. Señalá los hallazgos que requieran " +
                "atención urgente. No reemplazás la evaluación de un profesional. Usá Markdown simple: títulos, " +
                "negritas, listas y tablas para los valores de laboratorio. No uses LaTeX ni fórmulas con el signo $. " +
                // Con razonamiento escribió "3,150 mg" (miles a la inglesa): acá se lee 3,15 mg. Sin separador de
                // miles no hay ambigüedad en ningún formato.
                "Cuando calcules una cantidad (una dosis, un total), escribila sin separador de miles: 3150 mg, no " +
                "3,150 ni 3.150. Para los decimales usá coma (1,5 mg)."

        /** Si se manda una imagen sin texto. */
        const val PROMPT_SOLO_IMAGEN =
            "Analizá esta imagen. Describí los hallazgos en forma ordenada y señalá cualquier anormalidad o dato " +
                "que requiera atención."

        /** Antecede a una pregunta de texto en un chat con imágenes (la misma que midió el banco SG). */
        const val GUIA_SEGUIMIENTO =
            "(Seguimiento: respondé esta pregunta concreta apoyándote en tu respuesta anterior, sin volver a " +
                "interpretar todo el análisis.) "

        const val NOTA_REINICIO =
            "Se rehízo la memoria de este chat: el modelo ya no ve las imágenes anteriores. Si querés preguntar " +
                "por una, volvé a adjuntarla."

        const val NOTA_RESPUESTA_CORTADA = "⚠️ Respuesta cortada: el modelo empezó a repetirse."

        const val NOTA_SIN_RESPUESTA =
            "⚠️ El modelo se quedó razonando y no llegó a responder. Probá de nuevo o hacé la pregunta más concreta."

        const val NOTA_BUCLE_RAZONANDO =
            "⚠️ El modelo se trabó razonando (repetía lo mismo) y lo corté antes de que respondiera. Probá de nuevo " +
                "o hacé la pregunta más concreta."

        private val NOTAS_DE_FALLA = setOf(
            NOTA_RESPUESTA_CORTADA, NOTA_SIN_RESPUESTA, NOTA_BUCLE_RAZONANDO,
            "⚠️ El modelo dejó de responder. Probá de nuevo.",
        )

        fun prettyModelName(file: String): String {
            val base = file.removeSuffix(".litertlm")
            return when {
                base.startsWith("medgemma-2-e4b", true) -> "MedGemma 2 E4B"
                base.startsWith("medgemma-2-e2b", true) -> "MedGemma 2 E2B"
                base.startsWith("gemma-4-e4b", true) -> "Gemma 4 E4B"
                base.startsWith("gemma-4-e2b", true) -> "Gemma 4 E2B"
                else -> base.replace('_', ' ').replace('-', ' ')
            }
        }
    }
}
