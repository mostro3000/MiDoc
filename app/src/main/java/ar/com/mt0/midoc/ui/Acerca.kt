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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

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
                    "Consultas de salud con MedGemma 2, el modelo de IA médica de Google, corriendo entero en el " +
                        "teléfono: sin internet y sin servidores. Lee texto e imágenes.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(14.dp))
                Text("Versión $version", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                val gris = MaterialTheme.colorScheme.onSurfaceVariant
                Text(estado, style = MaterialTheme.typography.bodySmall, color = gris, textAlign = TextAlign.Center)
                Text("Imágenes a 1120 tokens, siempre con razonamiento", style = MaterialTheme.typography.bodySmall,
                    color = gris, textAlign = TextAlign.Center)
                memoria?.let { (usados, tope) ->
                    Text("Memoria del chat actual: $usados de $tope tokens", style = MaterialTheme.typography.bodySmall,
                        color = gris, textAlign = TextAlign.Center)
                }
                Text(
                    if (conversaciones == 1) "1 conversación guardada" else "$conversaciones conversaciones guardadas",
                    style = MaterialTheme.typography.bodySmall, color = gris,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "No reemplaza la consulta médica.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.height(4.dp))
                // La firma de la familia, como en el huevo de pascua.
                Text("h4ck3.ar", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.tertiary)
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text("Cerrar") } },
    )
}

/** Aviso médico: obligatorio la primera vez (no se cierra tocando afuera), después se relee desde el menú. */
@Composable
fun DialogoAviso(primeraVez: Boolean, onAceptar: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!primeraVez) onAceptar() },
        properties = DialogProperties(dismissOnBackPress = !primeraVez, dismissOnClickOutside = !primeraVez),
        icon = { Icon(Iconos.HealthAndSafety, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
        title = { Text("Antes de usar MiDoc", textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Punto("MiDoc usa MedGemma 2, un modelo de inteligencia artificial. Puede equivocarse, pasar por alto " +
                    "datos importantes o inventarlos.")
                Punto("No reemplaza la consulta, el diagnóstico ni el informe de un profesional de la salud.")
                Punto("Con imágenes (radiografías, fotos de análisis, de la piel) puede no ver una lesión: un " +
                    "«normal» del modelo no descarta nada.")
                Punto("Ante una urgencia, llamá al 107 o al 911.")
                Punto("Todo corre en el teléfono: las consultas y las imágenes no salen del equipo y la app no usa " +
                    "internet.")
            }
        },
        confirmButton = { Button(onClick = onAceptar) { Text(if (primeraVez) "Entendido" else "Cerrar") } },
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
