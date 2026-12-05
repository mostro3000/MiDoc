package ar.com.mt0.midoc.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import ar.com.mt0.midoc.R

private val Claro = lightColorScheme(
    primary = Color(0xFF4338CA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0E7490),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFFBE123C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE4E6),
    onTertiaryContainer = Color(0xFF4C0519),
    background = Color(0xFFF8FAFF),
    surface = Color(0xFFF8FAFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F4FC),
    surfaceContainer = Color(0xFFECEFFA),
    surfaceContainerHigh = Color(0xFFE6E9F6),
    surfaceContainerHighest = Color(0xFFE0E4F2),
    surfaceVariant = Color(0xFFE0E4F2),
    onSurfaceVariant = Color(0xFF454A5E),
)

private val Oscuro = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF67E8F9),
    onSecondary = Color(0xFF083344),
    secondaryContainer = Color(0xFF155E75),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = Color(0xFFFDA4AF),
    onTertiary = Color(0xFF4C0519),
    tertiaryContainer = Color(0xFF881337),
    onTertiaryContainer = Color(0xFFFFE4E6),
    background = Color(0xFF0F1220),
    surface = Color(0xFF0F1220),
    surfaceContainerLowest = Color(0xFF0A0D18),
    surfaceContainerLow = Color(0xFF151929),
    surfaceContainer = Color(0xFF191D2E),
    surfaceContainerHigh = Color(0xFF212639),
    surfaceContainerHighest = Color(0xFF2B3045),
    surfaceVariant = Color(0xFF2B3045),
    onSurfaceVariant = Color(0xFFC3C7DA),
)

@Composable
fun MiDocTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Oscuro else Claro, content = content)
}

/**
 * El ícono de la app en un círculo (barra superior, vacío del chat, "Acerca de"): las dos capas del ícono
 * adaptativo, agrandadas 1,5 veces como las recorta el launcher (se ven los 72 dp centrales de los 108).
 */
@Composable
fun LogoMiDoc(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        for (capa in intArrayOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground))
            Image(painterResource(capa), contentDescription = null, modifier = Modifier.fillMaxSize().scale(1.5f))
    }
}
