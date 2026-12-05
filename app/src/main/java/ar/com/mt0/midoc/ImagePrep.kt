package ar.com.mt0.midoc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Prepara las imágenes antes de mandarlas al modelo. El runtime decodifica con stb_image (fase 0): no lee HEIC ni
 * WebP y no aplica la rotación EXIF. ImageDecoder sí (incluido EXIF), así que acá se decodifica, se achica a lo
 * que el presupuesto de 1120 tokens aprovecha de verdad (el runtime reescala a ~10 mil parches de 16×16 ≈ 2,6 MP)
 * y se guarda como JPEG en files/imagenes/. Ese archivo es el que va al modelo, al historial y a la exportación.
 */
object ImagePrep {

    /** Píxeles máximos: 1120 tokens ≈ 10.080 parches de 16×16. */
    private const val MAX_PIXELS = 2_600_000

    /** Lado mayor máximo (una foto muy alargada no pasa de esto). */
    private const val MAX_SIDE = 2048

    fun dir(ctx: Context) = File(ctx.filesDir, "imagenes").apply { mkdirs() }

    fun file(ctx: Context, name: String) = File(dir(ctx), name)

    /** Decodifica [uri], la achica si hace falta y la guarda. Devuelve el nombre del archivo. */
    fun importar(ctx: Context, uri: Uri): String {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val s = escala(w, h)
            if (s < 1.0) decoder.setTargetSize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
        }
        // PNG con transparencia: fondo blanco (el JPEG no tiene alfa y lo transparente saldría negro).
        val opaca = if (bmp.hasAlpha()) {
            Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888).also { out ->
                Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
                bmp.recycle()
            }
        } else bmp
        val name = "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        val f = file(ctx, name)
        f.outputStream().use { opaca.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        opaca.recycle()
        return name
    }

    private fun escala(w: Int, h: Int): Double {
        val porPixeles = sqrt(MAX_PIXELS.toDouble() / (w.toDouble() * h))
        val porLado = MAX_SIDE.toDouble() / max(w, h)
        return min(1.0, min(porPixeles, porLado))
    }

    /** Miniatura de [f] con el lado mayor cerca de [maxPx] (submuestreo en la decodificación, sin cargarla entera). */
    fun miniatura(f: File, maxPx: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
