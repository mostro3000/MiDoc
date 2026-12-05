@file:OptIn(ExperimentalApi::class)

package ar.com.mt0.midoc

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.util.Log
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import com.google.ai.edge.litertlm.ActivationDataType
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.NoRepeatNgramConfig
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Banco de pruebas de la fase 0 (ver docs/ANALYSIS.md). Carga un .litertlm con la configuración que llega
 * por extras del intent, corre las pruebas de files/bench/plan.json y agrega una línea JSON por prueba
 * a files/bench/results.jsonl. Al terminar crea files/bench/done_<tag> y mata el proceso: cada
 * configuración corre en un proceso limpio (la GPU y el engine no se reutilizan entre corridas).
 *
 *   adb shell am start -S -n ar.com.mt0.midoc/.BenchActivity --es tag A --es backend gpu \
 *       --es vision gpu --es act default --ei budget 280 --ei maxTokens 8192 \
 *       --es model gemma-4-E4B-it.litertlm --es tests digits_short,digits_long,hemograma,rx
 *
 * Pruebas con varios turnos sobre la MISMA Conversation (lo que hace la app): "turns": [{text, image?, think?}],
 * con "think" por mensaje (ThinkingConfig de sendMessageAsync) y "fill" para llenar la ventana con turnos de
 * relleno hasta que falle o pase maxTokens. El razonamiento se guarda aparte (canal "thought" de
 * Message.channels). Cada turno se anota además en files/bench/progress_<tag>.txt, por si el proceso muere.
 *
 * Gotchas heredados de ../IA (litertlm): sendMessageAsync puede no volver nunca (va en su hilo, con
 * vigilante por inactividad) y Conversation/Engine.close() pueden colgarse (en otro hilo, con tope).
 */
class BenchActivity : Activity() {

    private lateinit var view: TextView
    private val dir by lazy { File(filesDir, "bench").apply { mkdirs() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = TextView(this).apply { textSize = 12f; setPadding(32, 96, 32, 32) }
        setContentView(ScrollView(this).apply { addView(view) })
        val extras = intent.extras ?: Bundle()
        Thread({ runAll(extras) }, "bench").apply { isDaemon = true }.start()
    }

    private fun say(s: String) {
        Log.i(TAG, s)
        runOnUiThread { view.append(s + "\n") }
    }

    private fun backendOf(name: String, threads: Int): Backend? = when (name) {
        "gpu" -> Backend.GPU()
        "cpu" -> if (threads > 0) Backend.CPU(threads) else Backend.CPU()
        else -> null
    }

    private fun runAll(x: Bundle) {
        val tag = x.getString("tag") ?: "sin-tag"
        val modelName = x.getString("model") ?: "gemma-4-E4B-it.litertlm"
        val backend = x.getString("backend") ?: "gpu"
        val vision = x.getString("vision") ?: "gpu"
        val act = x.getString("act") ?: "default"
        val budget = x.getInt("budget", 280)
        val maxTokens = x.getInt("maxTokens", 8192)
        val threads = x.getInt("threads", 0)
        val maxImages = x.getInt("maxImages", 1)
        val wanted = (x.getString("tests") ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val cfg = JSONObject().put("tag", tag).put("model", modelName).put("backend", backend)
            .put("vision", vision).put("act", act).put("budget", budget).put("maxTokens", maxTokens)
            .put("threads", threads).put("maxImages", maxImages)
        say("== $cfg")
        progressFile = File(dir, "progress_$tag.txt")
        val model = File(File(filesDir, "models"), modelName)
        val plan = JSONObject(File(dir, "plan.json").readText()).getJSONArray("tests")
        val tests = (0 until plan.length()).map { plan.getJSONObject(it) }
            .filter { wanted.isEmpty() || it.getString("id") in wanted }

        // Qué trae el archivo (modalidades, presupuesto máximo de visión).
        runCatching {
            ModelInfo.from(model.absolutePath).use { mi ->
                val m = mi.inputModalities()
                cfg.put("model_vision", m.vision).put("model_audio", m.audio)
                runCatching { cfg.put("model_max_vision_budget", mi.maxVisionTokenBudget()) }
            }
        }.onFailure { cfg.put("model_info_error", it.toString()) }

        var engine: Engine? = null
        try {
            ExperimentalFlags.enableBenchmark = true
            if (budget > 0) ExperimentalFlags.visualTokenBudget = budget
            val t0 = System.nanoTime()
            val eng = Engine(
                EngineConfig(
                    modelPath = model.absolutePath,
                    backend = backendOf(backend, threads) ?: Backend.GPU(),
                    visionBackend = backendOf(vision, threads),
                    audioBackend = null,
                    maxNumTokens = maxTokens,
                    maxNumImages = if (vision == "none") null else maxImages,
                    // Una caché por combinación: que los kernels compilados para FP32 no pisen los de FP16.
                    cacheDir = File(cacheDir, "lrt-$backend-$vision-$act").apply { mkdirs() }.absolutePath,
                    activationDataType = when (act) {
                        "f32" -> ActivationDataType.FLOAT32
                        "f16" -> ActivationDataType.FLOAT16
                        else -> null
                    },
                )
            )
            eng.initialize()
            engine = eng
            val loadS = (System.nanoTime() - t0) / 1e9
            cfg.put("load_s", loadS).put("mem_after_load", mem())
            say("motor listo en %.1f s".format(loadS))
        } catch (e: Throwable) {
            Log.e(TAG, "no cargó", e)
            write(JSONObject().put("cfg", cfg).put("test", "load").put("ok", false).put("error", e.toString()))
            finishRun(tag, null, "load-error")
            return
        }

        var aborted = false
        for (t in tests) {
            if (aborted) {
                write(JSONObject().put("cfg", cfg).put("test", t.getString("id")).put("ok", false)
                    .put("error", "omitida: el motor quedó tomado por una prueba anterior"))
                continue
            }
            val r = runTest(engine!!, t)
            r.put("cfg", cfg)
            write(r)
            say("${t.getString("id")}: ok=${r.optBoolean("ok")} ${r.optJSONObject("bench") ?: ""} ${r.optString("error")}")
            if (r.optBoolean("timeout")) aborted = true
            Thread.sleep(3000)
        }
        finishRun(tag, engine, if (aborted) "aborted" else "ok")
    }

    private var progressFile: File? = null

    private fun progress(line: String) = synchronized(this) {
        runCatching { progressFile?.appendText(line + "\n") }
    }

    /** Resultado de un turno: texto y razonamiento por separado, tiempos y tokens. */
    private class Turn(
        val answer: String, val thought: String, val chunks: Int, val ttftAny: Double?, val ttftText: Double?,
        val total: Double, val timeout: Boolean, val error: Throwable?,
    )

    private fun sendTurn(
        conv: Conversation, parts: List<Content>, think: Boolean?, appPenalties: Boolean, maxOutMsg: Int? = null,
        budget: Int = -1,
    ): Turn {
        val done = CountDownLatch(1)
        val text = StringBuffer()
        val thought = StringBuffer()
        val chunks = AtomicInteger(0)
        val err = AtomicReference<Throwable?>(null)
        val t0 = System.nanoTime()
        val firstAny = AtomicLong(-1)
        val firstText = AtomicLong(-1)
        val lastNs = AtomicLong(t0)
        val cb = object : MessageCallback {
            override fun onMessage(message: Message) {
                val now = System.nanoTime()
                firstAny.compareAndSet(-1, now - t0)
                lastNs.set(now)
                chunks.incrementAndGet()
                val tx = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                if (tx.isNotEmpty()) {
                    firstText.compareAndSet(-1, now - t0)
                    text.append(tx)
                }
                message.channels["thought"]?.let { thought.append(it) }
                // Otros canales (por si el razonamiento viniera con otro nombre).
                message.channels.filterKeys { it != "thought" }.forEach { (k, v) -> thought.append("[$k]").append(v) }
            }

            override fun onDone() = done.countDown()
            override fun onError(error: Throwable) {
                err.set(error); done.countDown()
            }
        }
        Thread({
            try {
                conv.sendMessageAsync(
                    Contents.of(parts), cb,
                    noRepeatNgramConfig = if (appPenalties) NoRepeatNgramConfig(24, 512) else null,
                    // maxOutMsg: tope por mensaje, como lo pasa la app (el banco lo fija en la conversación).
                    maxOutputToken = maxOutMsg,
                    thinkingConfig = think?.let { ThinkingConfig(it, budget) },
                )
            } catch (e: Throwable) {
                err.set(e); done.countDown()
            }
        }, "litertlm-send").apply { isDaemon = true }.start()
        var timeout = false
        while (!done.await(2, TimeUnit.SECONDS)) {
            if ((System.nanoTime() - lastNs.get()) / 1e9 > IDLE_TIMEOUT_S) { timeout = true; break }
        }
        fun s(ns: Long) = if (ns >= 0) ns / 1e9 else null
        return Turn(text.toString(), thought.toString(), chunks.get(), s(firstAny.get()), s(firstText.get()),
            (System.nanoTime() - t0) / 1e9, timeout, err.get())
    }

    private fun benchOf(conv: Conversation): JSONObject? = runCatching {
        val b = conv.getBenchmarkInfo()
        JSONObject()
            .put("ttft_s", b.timeToFirstTokenInSecond)
            .put("prefill_tokens", b.lastPrefillTokenCount)
            .put("prefill_tps", b.lastPrefillTokensPerSecond)
            .put("decode_tokens", b.lastDecodeTokenCount)
            .put("decode_tps", b.lastDecodeTokensPerSecond)
    }.getOrNull()

    private fun partsOf(o: JSONObject): List<Content> {
        val parts = mutableListOf<Content>()
        val img = o.optString("image", "")
        if (img.isNotEmpty()) parts += Content.ImageBytes(File(dir, img).readBytes())  // imagen antes del texto
        parts += Content.Text(o.getString("text"))
        return parts
    }

    private fun runTest(engine: Engine, t: JSONObject): JSONObject {
        val id = t.getString("id")
        val r = JSONObject().put("test", id).put("batt_temp_c_start", battTemp()).put("thermal_start", thermal())
        say("-- $id")
        progress("-- $id")
        val filter = if (t.has("filterThought")) t.getBoolean("filterThought") else null
        ExperimentalFlags.filterChannelContentFromKvCache = filter
        val conv = try {
            engine.createConversation(
                ConversationConfig(
                    // "system" vacío = sin system prompt (como el ejemplo de la ficha de MedGemma 2).
                    systemInstruction = t.optString("system", "").takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
                    samplerConfig = SamplerConfig(
                        t.optInt("topK", 40), t.optDouble("topP", 0.9),
                        t.optDouble("temperature", 0.45), t.optInt("seed", 7),
                    ),
                    maxOutputToken = t.optInt("maxOut", 1500),
                    // "thinkConv": "null" deja la conversación sin ThinkingConfig (el default del modelo): sirve para
                    // ver si el ThinkingConfig por mensaje solo actúa cuando la conversación no fija uno.
                    // "budget": tope de tokens de razonamiento (-1 = sin tope), en la conversación y en cada turno.
                    thinkingConfig = if (t.optString("thinkConv") == "null") null
                        else ThinkingConfig(t.optBoolean("think", false), t.optInt("budget", -1)),
                )
            )
        } catch (e: Throwable) {
            ExperimentalFlags.filterChannelContentFromKvCache = null
            return r.put("ok", false).put("error", "createConversation: $e")
        }
        val appPen = t.optString("penalties") == "app"
        val turnsJson = t.optJSONArray("turns")
        val specs: List<JSONObject> = if (turnsJson != null) (0 until turnsJson.length()).map { turnsJson.getJSONObject(it) }
        else listOf(t)
        val fill = t.optJSONObject("fill")
        val out = org.json.JSONArray()
        var last: Turn? = null
        var timeout = false
        var failed: Throwable? = null

        fun record(n: Int, spec: JSONObject, tr: Turn) {
            val ctx = if (!tr.timeout) runCatching { conv.getTokenCount() }.getOrNull() else null
            val o = JSONObject().put("n", n).put("image", spec.optString("image", ""))
                .put("think", if (spec.has("think")) spec.getBoolean("think") else JSONObject.NULL)
                .put("ok", !tr.timeout && tr.error == null).put("error", tr.error?.toString() ?: "")
                .put("timeout", tr.timeout).put("total_s", tr.total)
                .put("ttft_any_s", tr.ttftAny ?: JSONObject.NULL).put("ttft_text_s", tr.ttftText ?: JSONObject.NULL)
                .put("chunks", tr.chunks).put("thought_chars", tr.thought.length)
                .put("context_tokens", ctx ?: JSONObject.NULL)
                .put("answer", tr.answer).put("thought", tr.thought.take(6000))
            if (!tr.timeout) benchOf(conv)?.let { o.put("bench", it) }
            out.put(o)
            progress("turno $n: ok=${o.getBoolean("ok")} ctx=$ctx total=%.1fs ttft=%s think=%d chars answer=%d chars err=%s"
                .format(tr.total, tr.ttftAny?.let { "%.1f".format(it) } ?: "-", tr.thought.length, tr.answer.length,
                    tr.error?.toString() ?: (if (tr.timeout) "timeout" else "")))
            say("   turno $n ctx=$ctx ${"%.1f".format(tr.total)}s think=${tr.thought.length} ans=${tr.answer.length}")
        }

        for ((n, spec) in specs.withIndex()) {
            val tr = sendTurn(conv, partsOf(spec), if (spec.has("think") && spec !== t) spec.getBoolean("think") else null, appPen,
                spec.optInt("maxOutMsg", 0).takeIf { it > 0 }, spec.optInt("budget", t.optInt("budget", -1)))
            record(n + 1, spec, tr)
            last = tr
            if (tr.timeout) { timeout = true; break }
            if (tr.error != null) { failed = tr.error; break }
        }
        if (fill != null && !timeout && failed == null) {
            val maxTurns = fill.optInt("max", 40)
            val spec = JSONObject().put("text", fill.getString("text"))
            for (k in 1..maxTurns) {
                val tr = sendTurn(conv, partsOf(spec), null, appPen)
                record(specs.size + k, spec, tr)
                last = tr
                if (tr.timeout) { timeout = true; break }
                if (tr.error != null) { failed = tr.error; break }
            }
        }
        ExperimentalFlags.filterChannelContentFromKvCache = null

        val lt = last
        r.put("ok", !timeout && failed == null).put("timeout", timeout)
            .put("error", failed?.toString() ?: (if (timeout) "sin tokens por ${IDLE_TIMEOUT_S}s" else ""))
        if (turnsJson != null || fill != null) r.put("turns", out)
        if (lt != null) {
            r.put("total_s", lt.total).put("ttft_s", lt.ttftAny ?: JSONObject.NULL)
                .put("ttft_text_s", lt.ttftText ?: JSONObject.NULL).put("chunks", lt.chunks)
                .put("answer", lt.answer).put("thought_chars", lt.thought.length).put("thought", lt.thought.take(6000))
        }
        if (!timeout) {
            benchOf(conv)?.let { r.put("bench", it) }
            runCatching { r.put("context_tokens", conv.getTokenCount()) }
        }
        r.put("mem", mem()).put("batt_temp_c_end", battTemp()).put("thermal_end", thermal())
        // Cerrar en otro hilo y con tope: close() puede colgarse (ver ../IA/CLAUDE.md).
        val closer = Thread { runCatching { conv.close() } }.apply { isDaemon = true; start() }
        closer.join(20_000)
        if (closer.isAlive) r.put("close_hung", true)
        return r
    }

    private fun finishRun(tag: String, engine: Engine?, status: String) {
        if (engine != null) {
            val closer = Thread { runCatching { engine.close() } }.apply { isDaemon = true; start() }
            closer.join(20_000)
        }
        File(dir, "done_$tag").writeText(status)
        say("== fin $tag ($status)")
        Thread.sleep(1500)
        runOnUiThread { finishAndRemoveTask() }
        Thread.sleep(500)
        Process.killProcess(Process.myPid())
    }

    private fun write(o: JSONObject) = synchronized(this) {
        File(dir, "results.jsonl").appendText(o.toString() + "\n")
    }

    private fun mem(): JSONObject {
        val o = JSONObject()
        runCatching {
            File("/proc/self/status").readLines()
                .filter { it.startsWith("VmHWM:") || it.startsWith("VmRSS:") }
                .forEach { o.put(it.substringBefore(':'), it.substringAfter(':').trim()) }
        }
        runCatching {
            val mi = Debug.MemoryInfo()
            Debug.getMemoryInfo(mi)
            for (k in listOf("summary.total-pss", "summary.graphics", "summary.native-heap", "summary.private-other"))
                o.put(k, mi.getMemoryStat(k))
        }
        return o
    }

    private fun battTemp(): Double {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    }

    private fun thermal(): Int = (getSystemService(POWER_SERVICE) as PowerManager).currentThermalStatus

    companion object {
        private const val TAG = "MiDocBench"

        /** Sin tokens durante este tiempo = colgado. Largo: el primer token llega recién después del prefill, y en CPU 5500 tokens de contexto tardan. */
        private const val IDLE_TIMEOUT_S = 600
    }
}
