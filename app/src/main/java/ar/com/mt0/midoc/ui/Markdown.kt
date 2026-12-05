package ar.com.mt0.midoc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ar.com.mt0.midoc.limpiarLatex

/**
 * Markdown liviano de ../IA (negrita, cursiva, código, viñetas, títulos) más lo que trae MedGemma: tablas (el
 * hemograma viene en tabla) y separadores. Las tablas son una grilla con columnas medidas y scroll horizontal.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val bloques = remember(text) { bloques(limpiarLatex(text)) }
    // La dirección sale del texto, no del idioma de la interfaz: una respuesta en inglés con la app en árabe va de
    // izquierda a derecha (el punto final, las viñetas y las columnas de las tablas incluidos), y al revés. Cada
    // párrafo toma la de su propio texto.
    val dir = remember(text) { direccionDe(text) } ?: LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (b in bloques) when (b) {
                is Bloque.Parrafo -> Text(
                    remember(b.s) { buildMarkdown(b.s) },
                    style = remember(b.s, style) { style.copy(textDirection = direccionTexto(b.s)) },
                )
                is Bloque.Tabla -> Tabla(b)
                Bloque.Regla -> HorizontalDivider(Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

/**
 * La dirección de la escritura que domina: cuenta las letras de derecha a izquierda (árabe, hebreo) contra las demás.
 * Con la primera letra, una respuesta en árabe que empieza con «HbA1c» quedaba entera de izquierda a derecha.
 * null si no hay letras con dirección propia (solo cifras o signos); el empate va de izquierda a derecha.
 */
fun direccionDe(s: CharSequence): LayoutDirection? {
    var ltr = 0
    var rtl = 0
    for (c in s) when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltr++
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> rtl++
    }
    return when {
        ltr == 0 && rtl == 0 -> null
        rtl > ltr -> LayoutDirection.Rtl
        else -> LayoutDirection.Ltr
    }
}

/** La dirección de un texto para un TextStyle: la de su escritura dominante, o la del contenido si no tiene letras. */
fun direccionTexto(s: CharSequence): TextDirection = when (direccionDe(s)) {
    LayoutDirection.Ltr -> TextDirection.Ltr
    LayoutDirection.Rtl -> TextDirection.Rtl
    null -> TextDirection.Content
}

private sealed interface Bloque {
    data class Parrafo(val s: String) : Bloque
    data class Tabla(val filas: List<List<String>>, val conEncabezado: Boolean) : Bloque
    data object Regla : Bloque
}

private val SEPARADOR_TABLA = Regex("""^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")
private val REGLA = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")

private fun esFilaDeTabla(l: String) = l.trimStart().startsWith("|")

private fun celdas(l: String): List<String> {
    var t = l.trim()
    if (t.startsWith("|")) t = t.substring(1)
    if (t.endsWith("|")) t = t.substring(0, t.length - 1)
    return t.split("|").map { it.trim() }
}

private fun bloques(text: String): List<Bloque> {
    val out = ArrayList<Bloque>()
    val parrafo = StringBuilder()
    fun cerrarParrafo() {
        val s = parrafo.toString().trim('\n')
        if (s.isNotBlank()) out.add(Bloque.Parrafo(s))
        parrafo.clear()
    }
    val lineas = text.lines()
    var i = 0
    while (i < lineas.size) {
        val l = lineas[i]
        if (esFilaDeTabla(l)) {
            cerrarParrafo()
            val filas = ArrayList<List<String>>()
            var encabezado = false
            while (i < lineas.size && esFilaDeTabla(lineas[i])) {
                val li = lineas[i]
                if (SEPARADOR_TABLA.matches(li)) {
                    if (filas.size == 1) encabezado = true
                } else {
                    filas.add(celdas(li))
                }
                i++
            }
            if (filas.isNotEmpty()) out.add(Bloque.Tabla(filas, encabezado))
            continue
        }
        if (REGLA.matches(l)) {
            cerrarParrafo()
            out.add(Bloque.Regla)
        } else {
            if (parrafo.isNotEmpty()) parrafo.append('\n')
            parrafo.append(l)
        }
        i++
    }
    cerrarParrafo()
    return out
}

@Composable
private fun Tabla(t: Bloque.Tabla) {
    val ncol = t.filas.maxOf { it.size }
    val measurer = rememberTextMeasurer()
    val normal = MaterialTheme.typography.bodyMedium
    val chica = MaterialTheme.typography.bodySmall
    val density = LocalDensity.current
    // Por columna, en px: ancho natural (la celda más larga en una sola línea) y mínimo (su palabra más larga).
    fun medir(style: TextStyle): List<Pair<Int, Int>> =
        (0 until ncol).map { c ->
            var natural = 0
            var minimo = 0
            t.filas.forEachIndexed { i, f ->
                val st = if (t.conEncabezado && i == 0) style.copy(fontWeight = FontWeight.Bold) else style
                val celda = f.getOrElse(c) { "" }.replace("**", "")
                natural = maxOf(natural, measurer.measure(AnnotatedString(celda), st, softWrap = false).size.width)
                val palabra = celda.split(' ', '\n').maxByOrNull { it.length }.orEmpty()
                minimo = maxOf(minimo, measurer.measure(AnnotatedString(palabra), st, softWrap = false).size.width)
            }
            natural to minimo
        }
    val medidasNormal = remember(t, normal) { medir(normal) }
    val medidasChica = remember(t, chica) { medir(chica) }
    val borde = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints {
        // Con letra grande (el S25 está a 1,3) ni las palabras más largas entran y la tabla se corría de costado,
        // con la última columna cortada en el borde: si pasa eso, la tabla va un punto más chica.
        val entra = remember(medidasNormal, maxWidth) { minimosEntran(medidasNormal, maxWidth, density) }
        val style = if (entra) normal else chica
        val medidas = if (entra) medidasNormal else medidasChica
        val anchos = remember(medidas, maxWidth) { repartirAnchos(medidas, maxWidth, density) }
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, borde, RoundedCornerShape(10.dp))
                .horizontalScroll(rememberScrollState())
        ) {
            Column {
                t.filas.forEachIndexed { i, fila ->
                    val esEnc = t.conEncabezado && i == 0
                    Row(
                        Modifier
                            .height(IntrinsicSize.Min)
                            .background(
                                when {
                                    esEnc -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    i % 2 == 0 -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.035f)
                                    else -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                }
                            )
                    ) {
                        for (c in 0 until ncol) {
                            Text(
                                remember(fila, c) { buildMarkdown(fila.getOrElse(c) { "" }) },
                                style = style,
                                fontWeight = if (esEnc) FontWeight.Bold else null,
                                modifier = Modifier.width(anchos[c]).fillMaxHeight().padding(horizontal = 9.dp, vertical = 6.dp),
                            )
                            if (c < ncol - 1) {
                                Box(Modifier.width(1.dp).fillMaxHeight().background(borde))
                            }
                        }
                    }
                    if (i < t.filas.size - 1) {
                        HorizontalDivider(Modifier.width(anchos.fold(0.dp) { a, b -> a + b } + (ncol - 1).dp), color = borde)
                    }
                }
            }
        }
    }
}

/** Ancho natural y mínimo de cada columna, en dp, con el relleno de la celda (9 dp de cada lado + redondeo). */
private fun anchosColumna(medidas: List<Pair<Int, Int>>, density: Density): Pair<List<Dp>, List<Dp>> {
    val relleno = 20.dp
    return with(density) {
        medidas.map { (n, m) ->
            val nat = (n.toDp() + relleno).coerceIn(44.dp, 320.dp)
            nat to (m.toDp() + relleno).coerceIn(44.dp, 150.dp).coerceAtMost(nat)
        }.unzip()
    }
}

/** Si la palabra más larga de cada columna entra a lo ancho (si no, la tabla se desplaza de costado). */
private fun minimosEntran(medidas: List<Pair<Int, Int>>, disponible: Dp, density: Density): Boolean {
    val minimos = anchosColumna(medidas, density).second
    return minimos.fold(0.dp) { a, b -> a + b } <= disponible - (medidas.size - 1).dp - 2.dp
}

/**
 * Anchos de columna que entran en [disponible]: si las columnas caben enteras, cada una lleva su ancho natural;
 * si no, cada una arranca de su mínimo (la palabra más larga) y el espacio que queda se reparte en proporción a
 * lo que le falta para el natural. Solo si ni los mínimos entran, la tabla se desplaza de costado.
 */
private fun repartirAnchos(medidas: List<Pair<Int, Int>>, disponible: Dp, density: Density): List<Dp> {
    val (naturales, minimos) = anchosColumna(medidas, density)
    val util = disponible - (medidas.size - 1).dp - 2.dp
    val sumaNat = naturales.fold(0.dp) { a, b -> a + b }
    val sumaMin = minimos.fold(0.dp) { a, b -> a + b }
    if (sumaNat <= util) return naturales
    if (sumaMin >= util) return minimos
    val flex = sumaNat - sumaMin
    val extra = util - sumaMin
    return naturales.indices.map { c -> minimos[c] + (naturales[c] - minimos[c]) * (extra / flex) }
}

// ---------- Markdown en línea (de ../IA, con viñetas "*   " de MedGemma) ----------

fun buildMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { idx, rawLine ->
        if (idx > 0) append('\n')
        var line = rawLine
        var headerStyle: SpanStyle? = null
        when {
            line.startsWith("#### ") -> { headerStyle = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp); line = line.substring(5) }
            line.startsWith("### ") -> { headerStyle = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp); line = line.substring(4) }
            line.startsWith("## ") -> { headerStyle = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp); line = line.substring(3) }
            line.startsWith("# ") -> { headerStyle = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp); line = line.substring(2) }
        }
        if (headerStyle == null) {
            val indent = line.length - line.trimStart().length
            val t = line.trimStart()
            if (t.startsWith("* ") || t.startsWith("- ") || t.startsWith("• ")) {
                line = " ".repeat(indent) + "•  " + t.substring(2).trimStart()
            }
        }
        if (headerStyle != null) withStyle(headerStyle) { appendInline(line) } else appendInline(line)
    }
}

private fun AnnotatedString.Builder.appendInline(s: String) {
    var i = 0
    while (i < s.length) {
        when {
            s.startsWith("**", i) -> {
                val end = s.indexOf("**", i + 2)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.substring(i + 2, end)) }
                    i = end + 2
                } else {
                    append(s.substring(i)); return
                }
            }
            s[i] == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)) { append(s.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append(s.substring(i)); return
                }
            }
            s[i] == '*' -> {
                val end = s.indexOf('*', i + 1)
                val inner = if (end > i + 1) s.substring(i + 1, end) else ""
                if (inner.isNotBlank() && !inner.first().isWhitespace() && !inner.last().isWhitespace()) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inner) }
                    i = end + 1
                } else {
                    append(s[i]); i++
                }
            }
            else -> {
                append(s[i]); i++
            }
        }
    }
}

/** Para el portapapeles: el texto sin marcas de Markdown. */
fun markdownPlano(text: String): String = buildMarkdown(limpiarLatex(text)).text
