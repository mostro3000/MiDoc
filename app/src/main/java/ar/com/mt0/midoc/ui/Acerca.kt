package ar.com.mt0.midoc.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import ar.com.mt0.midoc.R

/** "Acerca de": un toque en el título (seis seguidos abren el huevo de pascua). */
@Composable
fun DialogoAcerca(
    version: String,
    estado: String,
    memoria: Pair<Int, Int>?,
    conversaciones: Int,
    onCerrar: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCerrar,
        icon = { LogoMiDoc(76.dp) },
        title = {
            Text("MiDoc", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.acerca_texto),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.version, version), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                val gris = MaterialTheme.colorScheme.onSurfaceVariant
                Text(estado, style = MaterialTheme.typography.bodySmall, color = gris, textAlign = TextAlign.Center)
                Text(stringResource(R.string.imagenes_tokens), style = MaterialTheme.typography.bodySmall,
                    color = gris, textAlign = TextAlign.Center)
                memoria?.let { (usados, tope) ->
                    Text(stringResource(R.string.memoria_chat, usados, tope), style = MaterialTheme.typography.bodySmall,
                        color = gris, textAlign = TextAlign.Center)
                }
                Text(
                    pluralStringResource(R.plurals.conversaciones_guardadas, conversaciones, conversaciones),
                    style = MaterialTheme.typography.bodySmall, color = gris,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(R.string.no_reemplaza),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.height(4.dp))
                // La firma de la familia, como en el huevo de pascua.
                Text("h4ck3.ar", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.tertiary)
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cerrar)) } },
    )
}

/** Aviso médico: obligatorio la primera vez (no se cierra tocando afuera), después se relee desde el menú. */
@Composable
fun DialogoAviso(primeraVez: Boolean, onAceptar: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!primeraVez) onAceptar() },
        properties = DialogProperties(dismissOnBackPress = !primeraVez, dismissOnClickOutside = !primeraVez),
        icon = { Icon(Iconos.HealthAndSafety, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
        title = { Text(stringResource(R.string.antes_de_usar), textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Punto(stringResource(R.string.aviso_1))
                Punto(stringResource(R.string.aviso_2))
                Punto(stringResource(R.string.aviso_3))
                Punto(stringResource(R.string.aviso_urgencia))
                Punto(stringResource(R.string.aviso_privacidad))
            }
        },
        confirmButton = {
            Button(onClick = onAceptar) { Text(stringResource(if (primeraVez) R.string.entendido else R.string.cerrar)) }
        },
    )
}

@Composable
private fun Punto(texto: String) {
    Row(Modifier.padding(bottom = 10.dp)) {
        Text("•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(8.dp))
        Text(texto, style = MaterialTheme.typography.bodyMedium)
    }
}
