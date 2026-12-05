package ar.com.mt0.midoc

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * Texto de la interfaz que el ViewModel guarda sin armar: se resuelve al mostrarlo, con el idioma vigente. Al cambiar
 * de idioma Android recrea la Activity pero no el ViewModel, así que un String ya armado quedaría en el anterior.
 * Sin argumentos no pasa por String.format: "100 % local" no es un formato.
 */
class Txt(@StringRes val id: Int, vararg val args: Any) {
    fun en(ctx: Context): String = if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
}

@Composable
fun Txt.texto(): String = if (args.isEmpty()) stringResource(id) else stringResource(id, *args)

/** La línea de estado del motor: "MedGemma 2 E4B · GPU · 100 % local · memoria del chat reducida". */
@Composable
fun ChatViewModel.EstadoMotor.texto(): String {
    val partes = mutableListOf(modelo, backend, stringResource(R.string.local_100))
    for (n in notas) partes += n.texto()
    return partes.joinToString(" · ")
}
