package ar.com.mt0.midoc

/** `$…$` cortos de una línea (LaTeX en línea). */
private val LATEX_INLINE = Regex("""\$([^$\n]{1,120})\$""")
private val LATEX_TEXT = Regex("""\\(?:text|mathrm|textbf|mathbf|operatorname)\{([^}]*)\}""")

/**
 * Saca el LaTeX simple que a veces escribe el modelo pese al system prompt (con FP32 salió `$10,2 \text{ g/dL}$`):
 * deja "10,2 g/dL". Solo toca `$…$` que tengan una barra invertida o empiecen con un número, para no comerse un
 * "$" de un precio.
 */
fun limpiarLatex(s: String): String {
    if (s.indexOf('\\') < 0 && s.indexOf('$') < 0) return s
    var t = LATEX_INLINE.replace(s) { m ->
        val inner = m.groupValues[1]
        if (inner.contains('\\') || inner.trimStart().firstOrNull()?.isDigit() == true) inner.trim() else m.value
    }
    t = LATEX_TEXT.replace(t) { it.groupValues[1] }
    for ((a, b) in REEMPLAZOS) t = t.replace(a, b)
    return t
}

/** El orden importa: \geq antes que \ge, \leq antes que \le. */
private val REEMPLAZOS = listOf(
    "\\times" to "×", "\\cdot" to "·", "\\geq" to "≥", "\\leq" to "≤", "\\ge" to "≥", "\\le" to "≤",
    "\\approx" to "≈", "\\pm" to "±", "\\mu" to "µ", "\\%" to "%", "\\," to " ", "\\;" to " ", "\\ " to " ",
    "^{3}" to "³", "^{2}" to "²", "\\uparrow" to "↑", "\\downarrow" to "↓", "\\rightarrow" to "→", "\\to" to "→",
)
