@file:OptIn(ExperimentalApi::class)

package ar.com.mt0.midoc.llm

import android.content.Context
import android.os.SystemClock
import android.util.Log
import ar.com.mt0.midoc.R
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.NoRepeatNgramConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * MedGemma 2 E4B (o cualquier .litertlm de chat) vía LiteRT-LM 0.20.1: texto y visión en GPU.
 *
 * A diferencia de ../IA, la [Conversation] es PERSISTENTE por chat: el runtime no cachea los embeddings de imagen
 * (LiteRT-LM #4211), así que una repregunta sobre la misma foto solo es barata si la imagen sigue en la caché KV
 * de la misma conversación. Se rehace (con el historial en texto como `initialMessages`) al cambiar de chat, si
 * se cae, o si el próximo turno no entra en la ventana: las imágenes viejas no se reenvían.
 *
 * Gotchas heredados de ../IA (ver su CLAUDE.md), que siguen valiendo:
 * - `sendMessageAsync` puede no volver nunca: va en un hilo propio y un vigilante arrancado ANTES corta si no
 *   llegan tokens.
 * - `Conversation.close()` llamado desde el callback se cuelga: se cierra desde otro hilo.
 * - No hay cancelación real: un stop deja una generación "zombi" que se descarta hasta su onDone/onError. El
 *   semáforo de turno se libera recién ahí.
 */
class GemmaEngine(private val context: Context) {

    /** El vigilante cortó un turno que dejó de dar tokens: el ViewModel guarda la respuesta como fallida. */
    class Trabado(mensaje: String) : IllegalStateException(mensaje)

    /** Un turno del historial para rehacer la conversación (sin razonamiento ni imágenes). */
    data class Turno(val fromUser: Boolean, val text: String)

    /** Lo que va llegando de la generación: texto de la respuesta o razonamiento (canal "thought"). */
    sealed interface Delta {
        data class Texto(val s: String) : Delta
        data class Razonamiento(val s: String) : Delta

        /** La conversación se rehízo antes de este turno: el modelo ya no ve las imágenes anteriores. */
        data class Reiniciada(val turnosConservados: Int, val turnosDescartados: Int) : Delta
    }

    private var engine: Engine? = null
    private var conv: Conversation? = null
    private var convKey: Long = SIN_CHAT
    private var convSystem: String = ""

    /** Pedido de la app: no reusar la conversación actual (ver [descartarConversacion]). */
    @Volatile
    private var descartarAlProximo = false

    /**
     * Modo de razonamiento de la conversación viva y si ya tiene imágenes en la caché. En LiteRT-LM 0.20.1 el
     * razonamiento lo fija el PRIMER mensaje de la conversación: después, el ThinkingConfig por mensaje se ignora
     * en los dos sentidos (banco TK y TK2, 2026-12-05). Cambiar de modo obliga a rehacerla.
     */
    private var convThink = false
    private var convImages = false

    /** Un solo turno de generación a la vez (ver gotchas). */
    private val turnSemaphore = Semaphore(1, true)

    val isTurnBusy: Boolean get() = turnSemaphore.availablePermits() == 0

    var backendUsed: String = "?"
        private set

    /** false con el motor en CPU: la visión en CPU hace que Samsung mate la app (Heimdall, > 6 GB anónima). */
    var visionOk: Boolean = false
        private set

    /** Ventana total (prompt + respuesta) del motor. */
    val maxTokens: Int = MAX_TOKENS

    /** Tope de contexto que se usa de verdad: lo baja la app si el proceso muere generando (ver ChatViewModel). */
    @Volatile
    var contextLimit: Int = MAX_TOKENS - 256

    var imageBudget: Int = IMAGE_BUDGET
        private set

    /** Tokens que ocupa la conversación actual (se actualiza al terminar cada turno). */
    @Volatile
    var contextTokens: Int = 0
        private set

    fun load(modelPath: String, preferCpu: Boolean, budget: Int = IMAGE_BUDGET) {
        val hasVision = runCatching {
            ModelInfo.from(modelPath).use { it.inputModalities().vision }
        }.getOrDefault(true)
        // Presupuesto por imagen: en 0.20.1 funciona fijado ANTES de crear el motor (fase 0).
        ExperimentalFlags.visualTokenBudget = budget
        imageBudget = budget
        Log.i(TAG, "cargando ${File(modelPath).name} cpu=$preferCpu visión=$hasVision presupuesto=$budget")
        engine = if (preferCpu) {
            create(modelPath, Backend.CPU(), vision = false).also { backendUsed = "CPU"; visionOk = false }
        } else try {
            create(modelPath, Backend.GPU(), vision = hasVision).also { backendUsed = "GPU"; visionOk = hasVision }
        } catch (e: Throwable) {
            Log.w(TAG, "GPU falló, probando CPU (solo texto)", e)
            create(modelPath, Backend.CPU(), vision = false).also { backendUsed = "CPU"; visionOk = false }
        }
    }

    private fun create(path: String, backend: Backend, vision: Boolean): Engine {
        val gpu = backend is Backend.GPU
        val eng = Engine(
            EngineConfig(
                modelPath = path,
                backend = backend,
                visionBackend = if (vision) Backend.GPU() else null,
                audioBackend = null,
                maxNumTokens = MAX_TOKENS,
                maxNumImages = if (vision) MAX_IMAGES else null,
                // La misma carpeta que el banco de la fase 0 para GPU: los kernels ya compilados cargan en ~8 s.
                cacheDir = File(context.cacheDir, if (gpu) "lrt-gpu-gpu-default" else "lrt-cpu").apply { mkdirs() }
                    .absolutePath,
            )
        )
        eng.initialize()
        return eng
    }

    /**
     * Genera la respuesta a un mensaje del chat [chatKey], en streaming.
     *
     * @param historial turnos ANTERIORES del chat (sin el mensaje actual), del más viejo al más nuevo; solo se
     *   leen si hay que rehacer la conversación.
     * @param images JPEG ya preparados (ver ImagePrep); van antes del texto, como pide la ficha de MedGemma 2.
     * @param think razonamiento para este mensaje (la app lo prende siempre con imágenes).
     */
    fun ask(
        chatKey: Long,
        systemPrompt: String,
        historial: () -> List<Turno>,
        text: String,
        images: List<File>,
        think: Boolean,
    ): Flow<Delta> {
        val eng = engine ?: error(context.getString(R.string.modelo_no_cargado))
        return callbackFlow {
            if (!turnSemaphore.tryAcquire(180, TimeUnit.SECONDS)) {
                close(IllegalStateException(context.getString(R.string.modelo_ocupado)))
                return@callbackFlow
            }
            val turnReleased = AtomicBoolean(false)
            fun finishTurn() {
                if (turnReleased.compareAndSet(false, true)) turnSemaphore.release()
            }

            // Una conversación con imágenes no baja a "sin razonar": rehacerla en ese modo la dejaría sin ellas.
            val pensar = think || (conv != null && convKey == chatKey && convImages)
            val maxOut = if (pensar) MAX_OUT_THINK else MAX_OUT_TEXT
            // Lo que va a ocupar este turno: imágenes + texto (~3 chars por token, a lo seguro) + respuesta.
            val need = images.size * (imageBudget + 16) + text.length / 3 + 64 + maxOut
            if (need > contextLimit) {
                finishTurn()
                close(IllegalArgumentException(context.getString(R.string.mensaje_largo)))
                return@callbackFlow
            }
            val c: Conversation = try {
                val actual = conv
                val usados = actual?.let { runCatching { it.getTokenCount() }.getOrNull() } ?: 0
                val sirve = actual != null && convKey == chatKey && convSystem == systemPrompt &&
                    runCatching { actual.isAlive }.getOrDefault(false) && usados + need <= contextLimit &&
                    convThink == pensar && !descartarAlProximo
                if (sirve) actual!! else {
                    dropConversation()
                    val hist = historial()
                    val (msgs, descartados) = recortar(hist, contextLimit - need)
                    val nueva = eng.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(systemPrompt),
                            initialMessages = msgs,
                            // 0,45/40/0,9: el de ../IA. Copia números fiel (fase 0) y la ficha (1,0/64/0,95) no
                            // cambió nada en la radiografía.
                            samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.45),
                            // El mismo valor que el del primer mensaje (es el que manda; ver convThink).
                            thinkingConfig = razonamiento(pensar),
                        )
                    )
                    conv = nueva
                    descartarAlProximo = false
                    convKey = chatKey
                    convSystem = systemPrompt
                    convThink = pensar
                    convImages = false
                    Log.i(TAG, "conversación nueva: chat=$chatKey razonamiento=$pensar iniciales=${msgs.size} " +
                        "descartados=$descartados")
                    // El ViewModel decide si avisa (si había imágenes o quedaron turnos afuera).
                    if (hist.isNotEmpty()) trySend(Delta.Reiniciada(msgs.size, descartados))
                    nueva
                }
            } catch (e: Throwable) {
                finishTurn()
                close(e)
                return@callbackFlow
            }

            val uiCancelled = AtomicBoolean(false)
            val ended = AtomicBoolean(false)
            val started = AtomicBoolean(false)
            val lastToken = AtomicLong(System.currentTimeMillis())

            // Vigilante ANTES de llamar al native (ver gotchas). Antes del primer token hay más margen: la imagen
            // a 1120 tokens tarda 8–15 s en la GPU y el prefill de un historial largo también suma.
            launch {
                var tick = SystemClock.elapsedRealtime()
                while (!ended.get()) {
                    delay(5_000)
                    // Si el vigilante mismo llegó tarde, el proceso estuvo congelado: con la pantalla apagada o la app
                    // en segundo plano, Android la congela y la generación se frena entera. No es culpa del modelo:
                    // el plazo corre de nuevo desde ahora (2026-12-05: cortaba respuestas al desbloquear).
                    val ahora = SystemClock.elapsedRealtime()
                    if (ahora - tick > FREEZE_GAP_MS) lastToken.set(System.currentTimeMillis())
                    tick = ahora
                    val idle = System.currentTimeMillis() - lastToken.get()
                    val tope = if (started.get()) IDLE_TIMEOUT_MS else FIRST_TOKEN_TIMEOUT_MS
                    if (idle < tope) continue
                    if (!ended.compareAndSet(false, true)) break
                    Log.w(TAG, "sin tokens hace ${idle / 1000}s: cierre por vigilante")
                    runCatching { c.cancelProcess() }
                    // La conversación queda en un estado incierto: se descarta y se rehace en el próximo turno.
                    if (conv === c) dropConversation()
                    finishTurn()
                    close(Trabado(context.getString(R.string.modelo_trabado)))
                    break
                }
            }

            val callback = object : MessageCallback {
                override fun onMessage(message: Message) {
                    lastToken.set(System.currentTimeMillis())
                    started.set(true)
                    if (uiCancelled.get()) return
                    message.channels[CANAL_RAZONAMIENTO]?.takeIf { it.isNotEmpty() }?.let {
                        trySend(Delta.Razonamiento(it))
                    }
                    val t = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                    if (t.isNotEmpty()) trySend(Delta.Texto(t))
                }

                override fun onDone() {
                    if (!ended.compareAndSet(false, true)) return
                    // La conversación sigue viva para el próximo turno; el conteo se lee fuera del callback.
                    Thread {
                        contextTokens = runCatching { c.getTokenCount() }.getOrDefault(contextTokens)
                        finishTurn()
                    }.apply { isDaemon = true; name = "litertlm-done" }.start()
                    close()
                }

                override fun onError(error: Throwable) {
                    if (!ended.compareAndSet(false, true)) return
                    // Tras un stop del usuario el error es esperable y la conversación sigue sirviendo; si no, se
                    // rehace en el próximo turno (cerrarla acá, desde el callback, se colgaría).
                    if (!uiCancelled.get() && conv === c) dropConversation()
                    Thread { finishTurn() }.apply { isDaemon = true; name = "litertlm-error" }.start()
                    close(error)
                }
            }

            if (images.isNotEmpty()) convImages = true
            val parts = ArrayList<Content>(images.size + 1)
            for (f in images) parts += Content.ImageBytes(f.readBytes())
            parts += Content.Text(text)
            Thread {
                try {
                    c.sendMessageAsync(
                        Contents.of(parts),
                        callback,
                        // Sin RepetitionPenaltyConfig: penaliza tokens sueltos y puede tocar dígitos de un valor de
                        // laboratorio. NoRepeatNgram 24 solo corta bucles de 24 tokens idénticos.
                        noRepeatNgramConfig = NoRepeatNgramConfig(24, 512),
                        maxOutputToken = maxOut,
                        thinkingConfig = razonamiento(pensar),
                    )
                } catch (e: Throwable) {
                    callback.onError(e)
                }
            }.apply { isDaemon = true; name = "litertlm-send" }.start()

            // Stop del usuario: NO se cierra nada en caliente; se deja de mostrar y se intenta acelerar el final.
            awaitClose {
                uiCancelled.set(true)
                if (!ended.get()) runCatching { c.cancelProcess() }
            }
        }.buffer(Channel.UNLIMITED)
    }

    /**
     * Arma `initialMessages` con los turnos más recientes que entren en [presupuesto] tokens (estimados a 3
     * chars por token). Devuelve los mensajes y cuántos turnos quedaron afuera.
     */
    private fun recortar(historial: List<Turno>, presupuesto: Int): Pair<List<Message>, Int> {
        val tope = (presupuesto * 3).coerceAtLeast(0)
        var usados = 0
        var desde = historial.size
        while (desde > 0) {
            val largo = historial[desde - 1].text.length + 24
            if (usados + largo > tope) break
            usados += largo
            desde--
        }
        // Que arranque con un mensaje del usuario.
        while (desde < historial.size && !historial[desde].fromUser) desde++
        val msgs = historial.subList(desde, historial.size)
            .filter { it.text.isNotBlank() }
            .map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) }
        return msgs to desde
    }

    /**
     * Que el próximo turno rehaga la conversación con el historial que mande la app. Se usa tras una respuesta
     * fallida (bucle, vacía): si no, el modelo la ve como suya en el próximo turno y tiende a seguir el bucle. No
     * cierra nada ahora (puede estar terminando el turno en el native): se rehace dentro del turno siguiente.
     */
    fun descartarConversacion() {
        descartarAlProximo = true
    }

    /** Suelta la conversación actual y la cierra en otro hilo (sin esperar: close() puede colgarse). */
    private fun dropConversation() {
        val vieja = conv ?: return
        conv = null
        convKey = SIN_CHAT
        convThink = false
        convImages = false
        contextTokens = 0
        Thread { runCatching { vieja.close() } }.apply { isDaemon = true; name = "litertlm-close" }.start()
    }

    /** Olvida la conversación (p. ej. al borrar el chat que la usaba). Solo si no hay un turno en curso. */
    fun olvidar(chatKey: Long) {
        if (convKey != chatKey) return
        if (!turnSemaphore.tryAcquire()) return
        try {
            dropConversation()
        } finally {
            turnSemaphore.release()
        }
    }

    fun close() {
        runCatching { conv?.close() }
        conv = null
        runCatching { engine?.close() }
        engine = null
    }

    companion object {
        private const val TAG = "GemmaEngine"
        private const val SIN_CHAT = Long.MIN_VALUE
        const val MAX_TOKENS = 8192

        /** 1120 tokens por imagen: lo que evaluó la ficha; la imagen tarda 8–13 s en la GPU del S25. */
        const val IMAGE_BUDGET = 1120

        /** Imágenes por motor (EngineConfig.maxNumImages). La app manda como mucho [MAX_IMAGES_POR_MENSAJE]. */
        const val MAX_IMAGES = 4
        const val MAX_IMAGES_POR_MENSAJE = 2

        /** Tokens de salida (el razonamiento cuenta): con razonamiento, hasta THINK_BUDGET más la respuesta. */
        const val MAX_OUT_TEXT = 2048
        const val MAX_OUT_THINK = 3584

        /**
         * Tope de tokens de razonamiento por turno: un RESPALDO. Banco TB (2026-12-05): MedGemma 2 lo respeta
         * (LiteRT-LM fuerza el fin del razonamiento y el modelo responde), en el primer turno y en los siguientes.
         * El del primer turno con un análisis (~2900 chars, ~900 tokens: los dígitos van de a uno) entra; el de un
         * seguimiento con GUIA_SEGUIMIENTO llegó al tope y la respuesta forzada salió bien (banco SG).
         * Un razonamiento en bucle lo corta antes la app (líneas repetidas, ChatViewModel), porque la respuesta
         * forzada después de un bucle sale mal: en un seguimiento heredó del razonamiento «glucemia 131: normal».
         * Sin tope, ese bucle gastó los 3584 tokens de salida y no respondió nada.
         */
        const val THINK_BUDGET = 1536

        /** Conversación y mensaje llevan el mismo valor (el del primer mensaje es el que manda). */
        private fun razonamiento(pensar: Boolean) = ThinkingConfig(pensar, if (pensar) THINK_BUDGET else -1)

        /** Canal del razonamiento en Message.channels (así llega también en la API de Python). */
        const val CANAL_RAZONAMIENTO = "thought"

        private const val FIRST_TOKEN_TIMEOUT_MS = 120_000L
        private const val IDLE_TIMEOUT_MS = 30_000L

        /** Un tic del vigilante (cada 5 s) que llega con más de este atraso indica que el proceso estuvo congelado. */
        private const val FREEZE_GAP_MS = 15_000L
    }
}
