package ar.com.mt0.midoc

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Huevo de pascua de la familia MT (lo tienen todas las apps de la familia): cada app anima un
 * objeto de su dominio y lo firma con "h4ck3.ar".
 *
 * Acá el objeto es un monitor multiparamétrico. El electrocardiograma (derivación II) y la onda de pulso del oxímetro
 * se escriben de izquierda a derecha, con la barra de borrado de los monitores reales. El trazado es fisiológico y va
 * sincronizado con el latido lub-dub de la firma: el "lub" (primer ruido) cae justo después del QRS y el "dub"
 * (segundo ruido) al final de la onda T; el pulso llega al dedo ~0,2 s después de cada R. 50 lpm: el período de
 * 1,2 s del latido de la familia. En cada R el cabezal escupe chispas (el fuego de la familia) y suena un bip bajito.
 * Atrás, el starfield de MiMueble.
 *
 * Se abre con 6 toques sobre el título "MiDoc"; tocar la pantalla cierra.
 */
object EasterEgg {

    /** Mismos parámetros que el TapStreak de las otras apps de la familia. */
    const val TOQUES = 6
    const val VENTANA_MS = 1500L
    private const val FIRMA = "h4ck3.ar"

    /** Período del latido de la familia (s) y fase de la onda R dentro del ciclo (el "lub" está en 0,10). */
    private const val PERIODO = 1.2f
    private const val FASE_R = 0.075f

    /** Segundos que tarda el trazado en cruzar la pantalla (cuatro latidos). */
    private const val BARRIDO = 4.8f

    fun mostrar(ctx: Context) {
        val view = VistaHuevo(ctx)
        // Tema fullscreen: el diálogo cubre también la zona de la barra de estado (si no, asoma la app).
        val dialog = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        view.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { view.liberar() }
        dialog.show()
        // Inmersivo: el huevo se ve sin barras de sistema encima.
        dialog.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    /** Gaussiana circular sobre la fase del ciclo (0..1). */
    private fun g(fase: Float, centro: Float, ancho: Float, amp: Float): Float {
        var d = fase - centro
        if (d > 0.5f) d -= 1f
        if (d < -0.5f) d += 1f
        return amp * exp(-(d * d) / (2f * ancho * ancho))
    }

    /** ECG normal en derivación II: P, Q, R, S y T (PR 0,16 s; la T termina con el "dub"). */
    private fun ecg(fase: Float): Float =
        g(fase, 0.94f, 0.022f, 0.13f) +
            g(fase, 0.062f, 0.006f, -0.10f) +
            g(fase, FASE_R, 0.0075f, 1.0f) +
            g(fase, 0.090f, 0.007f, -0.24f) +
            g(fase, 0.30f, 0.042f, 0.30f)

    /** Onda de pulso del oxímetro: subida rápida, caída lenta y la muesca dícrota. */
    private fun pleth(fase: Float): Float {
        var x = fase - FASE_R - 0.17f
        x -= floor(x)
        val p = 0.12f
        val d = x - p
        val sistole = if (x < p) exp(-(d * d) / (2f * 0.04f * 0.04f)) else exp(-(d * d) / (2f * 0.13f * 0.13f))
        val muesca = -0.10f * exp(-((x - 0.29f) * (x - 0.29f)) / (2f * 0.018f * 0.018f)) +
            0.12f * exp(-((x - 0.35f) * (x - 0.35f)) / (2f * 0.03f * 0.03f))
        return (sistole + muesca).coerceAtLeast(0f)
    }

    private fun fase(t: Float): Float {
        val f = (t % PERIODO) / PERIODO
        return if (f < 0f) f + 1f else f
    }

    private class Chispa(var x: Float, var y: Float, var vx: Float, var vy: Float, var vida: Float, val vidaMax: Float)

    /** El bip del monitor en cada R, sintetizado en memoria (sin assets) y bajito: suena cada 1,2 s. */
    private class SonidoBip {
        private val sr = 44100
        private val datos = sintetizar()
        private val track: AudioTrack? = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setBufferSizeInBytes(datos.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
                .also { it.write(datos, 0, datos.size) }
        }.getOrNull()

        fun reproducir() {
            val t = track ?: return
            runCatching {
                if (t.playState != AudioTrack.PLAYSTATE_STOPPED) t.stop()
                t.reloadStaticData()
                t.play()
            }
        }

        fun liberar() = runCatching { track?.release() }

        private fun sintetizar(): ShortArray {
            val n = (sr * 0.09).toInt()
            return ShortArray(n) { i ->
                val t = i.toDouble() / sr
                // Ataque de 4 ms y caída exponencial: un "bip" redondo, sin clic.
                val env = min(1.0, t / 0.004) * exp(-t / 0.026)
                val v = 0.15 * env * (sin(2 * Math.PI * 980.0 * t) + 0.25 * sin(2 * Math.PI * 1960.0 * t))
                (v * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }

    private class VistaHuevo(ctx: Context) : View(ctx) {
        private val bip = SonidoBip()

        fun liberar() = bip.liberar()

        // Paleta del ícono: latido rosa, pulso cian, índigo para el monitor.
        private val rosa = Color.rgb(251, 113, 133)
        private val rosaOscuro = Color.rgb(225, 29, 72)
        private val cian = Color.rgb(34, 211, 238)
        private val indigo = Color.rgb(99, 102, 241)
        private val indigoClaro = Color.rgb(199, 210, 254)

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val trazo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
        // Rótulos en el idioma de la app (FC es HR en inglés, ЧСС en ruso...).
        private val rotuloModelo = "  · MedGemma 2 · " + ctx.getString(R.string.local_100)
        private val rotuloFc = ctx.getString(R.string.huevo_fc)
        private val rotuloLpm = ctx.getString(R.string.huevo_lpm)
        private val rng = Random()
        private val startNanos = System.nanoTime()
        private val density = resources.displayMetrics.density
        private val reloj = SimpleDateFormat("HH:mm", Locale.getDefault())

        private val starX: FloatArray
        private val starY: FloatArray
        private val starPhase: FloatArray
        private val chispas = ArrayList<Chispa>()

        private val monitor = RectF()
        private val pantalla = RectF()
        private val zonaEcg = RectF()
        private val zonaPleth = RectF()
        private val panel = RectF()
        private var cols = 0
        private var ecgV = FloatArray(0)
        private var plethV = FloatArray(0)
        private var colTotal = -1L
        private val camino = Path()

        private var t = 0f
        private var prevT = 0f
        private var ultimoLatido = Long.MIN_VALUE
        private var destello = 0f
        private var spo2 = 98
        private var spo2Balde = -1L
        private var hora = ""
        private var horaBalde = -1L

        init {
            // Starfield determinístico (la misma semilla que el resto de la familia: se ve igual siempre).
            val seeded = Random(11)
            starX = FloatArray(60) { seeded.nextFloat() }
            starY = FloatArray(60) { seeded.nextFloat() }
            starPhase = FloatArray(60) { seeded.nextFloat() * 6.2832f }
        }

        private fun dp(v: Float) = v * density

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            // Monitor centrado un poco arriba de la mitad (la firma va abajo, en 0,80, como en el resto de la familia);
            // acostado, el alto se limita para que no la pise.
            val mw = min(min(w * 0.92f, dp(560f)), h * 0.55f / 0.66f)
            val mh = mw * 0.66f
            val left = (w - mw) / 2f
            val top = max(h * 0.06f, h * 0.44f - mh / 2f)
            monitor.set(left, top, left + mw, top + mh)
            pantalla.set(monitor.left + dp(10f), monitor.top + dp(28f), monitor.right - dp(10f), monitor.bottom - dp(10f))
            val ondas = pantalla.width() * 0.70f
            zonaEcg.set(pantalla.left, pantalla.top, pantalla.left + ondas, pantalla.top + pantalla.height() * 0.62f)
            zonaPleth.set(pantalla.left, zonaEcg.bottom, pantalla.left + ondas, pantalla.bottom)
            panel.set(zonaEcg.right, pantalla.top, pantalla.right, pantalla.bottom)
            // Una muestra por píxel: el monitor arranca vacío y el primer barrido lo va llenando.
            cols = max(60, zonaEcg.width().toInt())
            ecgV = FloatArray(cols) { Float.NaN }
            plethV = FloatArray(cols) { Float.NaN }
            colTotal = (t / (BARRIDO / cols)).toLong()
        }

        override fun onDraw(canvas: Canvas) {
            t = (System.nanoTime() - startNanos) / 1_000_000_000f
            val dt = (t - prevT).coerceIn(0f, 0.05f)
            prevT = t
            val w = width.toFloat()
            val h = height.toFloat()

            canvas.drawColor(Color.BLACK)
            drawStars(canvas, w, h)
            if (cols > 0) {
                avanzar(dt)
                drawMonitor(canvas)
                drawOnda(canvas, ecgV, zonaEcg, rosa, dp(2.2f)) { v -> zonaEcg.top + zonaEcg.height() * (0.62f - 0.50f * v) }
                drawOnda(canvas, plethV, zonaPleth, cian, dp(2f)) { v ->
                    zonaPleth.bottom - zonaPleth.height() * (0.16f + 0.62f * v)
                }
                drawCabezal(canvas)
                drawPanel(canvas)
            }
            drawChispas(canvas)
            drawFirma(canvas, w, h)
            drawHint(canvas, w, h)

            postInvalidateOnAnimation()
        }

        /** Escribe las columnas nuevas del trazado, detecta cada R (bip, destello y chispas) y mueve las chispas. */
        private fun avanzar(dt: Float) {
            val porCol = BARRIDO / cols
            val objetivo = (t / porCol).toLong()
            var k = max(colTotal + 1, objetivo - cols + 1)
            while (k <= objetivo) {
                val c = (k % cols).toInt()
                val tc = k * porCol
                // Cuatro submuestras por columna: se queda con la más alejada de la base (no se pierde el pico de R).
                var mejor = 0f
                for (i in 0 until 4) {
                    val v = ecg(fase(tc + porCol * i / 4f))
                    if (abs(v) > abs(mejor)) mejor = v
                }
                ecgV[c] = mejor
                plethV[c] = pleth(fase(tc))
                k++
            }
            colTotal = objetivo

            val latido = floor((t - FASE_R * PERIODO) / PERIODO).toLong()
            if (latido != ultimoLatido) {
                if (ultimoLatido != Long.MIN_VALUE) {
                    bip.reproducir()
                    destello = 1f
                    val (x, y) = cabezal()
                    emitirChispas(x, y, 12)
                }
                ultimoLatido = latido
            }
            destello = (destello - dt * 2.8f).coerceAtLeast(0f)

            val balde = (t / 4f).toLong()
            if (balde != spo2Balde) {
                spo2Balde = balde
                spo2 = 97 + Random(balde * 7919L).nextInt(3)
            }
            val minuto = System.currentTimeMillis() / 30_000L
            if (minuto != horaBalde) {
                horaBalde = minuto
                hora = reloj.format(Date())
            }

            var i = chispas.size - 1
            while (i >= 0) {
                val s = chispas[i]
                s.vida += dt
                s.x += s.vx * dt
                s.y += s.vy * dt + dp(160f) * s.vida * dt   // gravedad leve
                if (s.vida >= s.vidaMax) chispas.removeAt(i)
                i--
            }
            while (chispas.size > 240) chispas.removeAt(0)
        }

        private fun cabezal(): Pair<Float, Float> {
            val c = (colTotal % cols).toInt()
            val x = zonaEcg.left + c * zonaEcg.width() / cols
            val v = ecgV[c].takeIf { !it.isNaN() } ?: 0f
            return x to zonaEcg.top + zonaEcg.height() * (0.62f - 0.50f * v)
        }

        private fun emitirChispas(x: Float, y: Float, n: Int) {
            for (k in 0 until n) {
                val a = -1.5708f + (rng.nextFloat() - 0.5f) * 2.4f    // hacia arriba, abierto
                val v = dp(60f) + rng.nextFloat() * dp(170f)
                chispas.add(Chispa(x, y, cos(a) * v, sin(a) * v, 0f, 0.3f + rng.nextFloat() * 0.45f))
            }
        }

        private fun drawStars(canvas: Canvas, w: Float, h: Float) {
            paint.style = Paint.Style.FILL
            for (i in starX.indices) {
                val tw = 0.5f + 0.5f * sin(t * 2f + starPhase[i])
                paint.color = Color.argb((20 + 60 * tw).toInt(), 210, 215, 250)
                canvas.drawCircle(starX[i] * w, starY[i] * h, dp(1.2f), paint)
            }
        }

        /** Gabinete, pantalla con grilla, divisiones y rótulos. */
        private fun drawMonitor(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(13, 17, 33)
            paint.setShadowLayer(dp(18f), 0f, dp(6f), Color.argb(160, 0, 0, 0))
            canvas.drawRoundRect(monitor, dp(18f), dp(18f), paint)
            paint.clearShadowLayer()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.5f)
            paint.color = Color.rgb(37, 46, 80)
            canvas.drawRoundRect(monitor, dp(18f), dp(18f), paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(4, 7, 18)
            canvas.drawRoundRect(pantalla, dp(8f), dp(8f), paint)

            // Grilla: fina cada 10 dp, marcada cada 50 dp (como el papel del ECG).
            paint.style = Paint.Style.STROKE
            val ondas = RectF(pantalla.left, pantalla.top, zonaEcg.right, pantalla.bottom)
            var x = ondas.left
            var n = 0
            while (x <= ondas.right) {
                paint.strokeWidth = if (n % 5 == 0) dp(0.8f) else dp(0.5f)
                paint.color = Color.argb(if (n % 5 == 0) 40 else 16, Color.red(indigo), Color.green(indigo), Color.blue(indigo))
                canvas.drawLine(x, ondas.top, x, ondas.bottom, paint)
                x += dp(10f); n++
            }
            var y = ondas.top
            n = 0
            while (y <= ondas.bottom) {
                paint.strokeWidth = if (n % 5 == 0) dp(0.8f) else dp(0.5f)
                paint.color = Color.argb(if (n % 5 == 0) 40 else 16, Color.red(indigo), Color.green(indigo), Color.blue(indigo))
                canvas.drawLine(ondas.left, y, ondas.right, y, paint)
                y += dp(10f); n++
            }
            paint.strokeWidth = dp(1f)
            paint.color = Color.rgb(37, 46, 80)
            canvas.drawLine(zonaEcg.left, zonaEcg.bottom, zonaEcg.right, zonaEcg.bottom, paint)
            canvas.drawLine(panel.left, panel.top + dp(6f), panel.left, panel.bottom - dp(6f), paint)

            // Rótulos del gabinete.
            texto.textSize = dp(11f)
            texto.color = indigoClaro
            texto.textAlign = Paint.Align.LEFT
            texto.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            canvas.drawText("MiDoc", monitor.left + dp(14f), monitor.top + dp(19f), texto)
            texto.typeface = Typeface.MONOSPACE
            texto.color = Color.argb(150, Color.red(indigoClaro), Color.green(indigoClaro), Color.blue(indigoClaro))
            canvas.drawText(rotuloModelo, monitor.left + dp(14f) + texto.measureText("MiDoc"),
                monitor.top + dp(19f), texto)
            texto.textAlign = Paint.Align.RIGHT
            texto.color = indigoClaro
            canvas.drawText(hora, monitor.right - dp(14f), monitor.top + dp(19f), texto)

            texto.textAlign = Paint.Align.LEFT
            texto.textSize = dp(10f)
            texto.color = rosa
            canvas.drawText("II  x1", zonaEcg.left + dp(6f), zonaEcg.top + dp(14f), texto)
            texto.color = cian
            canvas.drawText("Pleth", zonaPleth.left + dp(6f), zonaPleth.top + dp(14f), texto)
        }

        /** Trazado con resplandor; la barra de borrado va justo delante del cabezal. */
        private fun drawOnda(canvas: Canvas, valores: FloatArray, zona: RectF, color: Int, ancho: Float, y: (Float) -> Float) {
            val head = (colTotal % cols).toInt()
            val hueco = max(8, (cols * 0.05f).toInt())
            camino.reset()
            var abierto = false
            for (c in 0 until cols) {
                val adelante = ((c - head) % cols + cols) % cols
                val v = valores[c]
                if (adelante in 1..hueco || v.isNaN()) {
                    abierto = false
                    continue
                }
                val px = zona.left + c * zona.width() / cols
                val py = y(v)
                if (!abierto) {
                    camino.moveTo(px, py)
                    abierto = true
                } else {
                    camino.lineTo(px, py)
                }
            }
            trazo.color = color
            trazo.alpha = 55
            trazo.strokeWidth = ancho * 3.4f
            canvas.drawPath(camino, trazo)
            trazo.alpha = 255
            trazo.strokeWidth = ancho
            canvas.drawPath(camino, trazo)
        }

        private fun drawCabezal(canvas: Canvas) {
            val (x, y) = cabezal()
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.setShadowLayer(dp(8f + 10f * destello), 0f, 0f, rosa)
            canvas.drawCircle(x, y, dp(2.8f + 1.6f * destello), paint)
            paint.clearShadowLayer()
        }

        /** Números: frecuencia cardíaca con el corazón que late en cada R, y la saturación. */
        private fun drawPanel(canvas: Canvas) {
            val cx = panel.centerX()
            val alto = panel.height()
            texto.textAlign = Paint.Align.LEFT
            texto.typeface = Typeface.MONOSPACE
            texto.textSize = dp(11f)
            texto.color = rosa
            canvas.drawText(rotuloFc, panel.left + dp(10f), panel.top + dp(16f), texto)
            // Corazón que late con la R.
            val r = dp(5f) * (1f + 0.45f * destello)
            paint.style = Paint.Style.FILL
            paint.color = rosa
            paint.setShadowLayer(dp(4f + 8f * destello), 0f, 0f, rosaOscuro)
            corazon(canvas, panel.right - dp(16f), panel.top + dp(12f), r)
            paint.clearShadowLayer()

            texto.textAlign = Paint.Align.CENTER
            texto.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            texto.textSize = min(alto * 0.27f, panel.width() * 0.42f)
            texto.color = rosa
            texto.setShadowLayer(dp(6f + 6f * destello), 0f, 0f, rosaOscuro)
            canvas.drawText("50", cx, panel.top + alto * 0.42f, texto)
            texto.clearShadowLayer()
            texto.typeface = Typeface.MONOSPACE
            texto.textSize = dp(10f)
            canvas.drawText(rotuloLpm, cx, panel.top + alto * 0.51f, texto)

            texto.textAlign = Paint.Align.LEFT
            texto.textSize = dp(11f)
            texto.color = cian
            canvas.drawText("SpO₂", panel.left + dp(10f), panel.top + alto * 0.62f, texto)
            texto.textAlign = Paint.Align.CENTER
            texto.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            texto.textSize = min(alto * 0.22f, panel.width() * 0.36f)
            texto.setShadowLayer(dp(6f), 0f, 0f, Color.rgb(8, 145, 178))
            canvas.drawText("$spo2", cx, panel.top + alto * 0.86f, texto)
            texto.clearShadowLayer()
            texto.typeface = Typeface.MONOSPACE
            texto.textSize = dp(10f)
            canvas.drawText("%", cx, panel.top + alto * 0.95f, texto)
        }

        /** Corazón con dos curvas de Bézier, centrado en (cx, cy) con "radio" r. */
        private fun corazon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
            val p = Path()
            p.moveTo(cx, cy + r * 0.95f)
            p.cubicTo(cx - r * 1.9f, cy - r * 0.1f, cx - r * 0.9f, cy - r * 1.35f, cx, cy - r * 0.45f)
            p.cubicTo(cx + r * 0.9f, cy - r * 1.35f, cx + r * 1.9f, cy - r * 0.1f, cx, cy + r * 0.95f)
            p.close()
            canvas.drawPath(p, paint)
        }

        private fun drawChispas(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            for (s in chispas) {
                val frac = 1f - (s.vida / s.vidaMax)
                val alpha = (255f * min(1f, frac * 1.4f)).toInt().coerceIn(0, 255)
                // Blanco → amarillo → naranja → rojo por edad (el fuego de la familia).
                paint.color = when {
                    frac > 0.75f -> Color.argb(alpha, 255, 250, 210)
                    frac > 0.45f -> Color.argb(alpha, 255, 210, 90)
                    frac > 0.20f -> Color.argb(alpha, 240, 130, 40)
                    else -> Color.argb(alpha, 200, 45, 35)
                }
                canvas.drawCircle(s.x, s.y, dp(1.4f) + frac * dp(1.8f), paint)
            }
        }

        private fun drawFirma(canvas: Canvas, w: Float, h: Float) {
            // Latido lub-dub de la familia: dos gaussianas por ciclo de 1,2 s (el mismo ciclo que el ECG).
            val phase = (t % PERIODO) / PERIODO
            val lub = exp(-((phase - 0.10f) * (phase - 0.10f)) / 0.004f)
            val dub = 0.6f * exp(-((phase - 0.34f) * (phase - 0.34f)) / 0.005f)
            val beat = 1f + 0.16f * (lub + dub)

            texto.typeface = Typeface.MONOSPACE
            texto.textAlign = Paint.Align.CENTER
            texto.textSize = min(w * 0.15f, dp(52f))
            texto.color = rosa
            texto.setShadowLayer(dp(18f), 0f, 0f, rosaOscuro)
            canvas.save()
            canvas.translate(w / 2f, h * 0.80f)
            canvas.scale(beat, beat)
            canvas.drawText(FIRMA, 0f, 0f, texto)
            canvas.restore()
            texto.clearShadowLayer()
        }

        private fun drawHint(canvas: Canvas, w: Float, h: Float) {
            val alpha = (140 + 80 * sin(t * 2f)).toInt().coerceIn(40, 220)
            texto.typeface = Typeface.MONOSPACE
            texto.textAlign = Paint.Align.CENTER
            texto.textSize = dp(13f)
            texto.color = Color.argb(alpha, Color.red(indigoClaro), Color.green(indigoClaro), Color.blue(indigoClaro))
            canvas.drawText(context.getString(R.string.huevo_volver), w / 2f, h - dp(48f), texto)
        }
    }
}
