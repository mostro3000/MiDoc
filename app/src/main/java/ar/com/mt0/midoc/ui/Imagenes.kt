package ar.com.mt0.midoc.ui

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import ar.com.mt0.midoc.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ar.com.mt0.midoc.ImagePrep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Miniaturas ya decodificadas (por nombre y tamaño): el scroll del chat no las vuelve a leer del disco. */
private val cache = LruCache<String, ImageBitmap>(64)

/** Miniatura con la proporción de la imagen, alto fijo. */
@Composable
fun Miniatura(name: String, alto: Dp, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { alto.roundToPx() }
    val key = "$name@$px"
    val bmp by produceState(initialValue = cache.get(key), key) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                ImagePrep.miniatura(ImagePrep.file(ctx, name), px * 2)?.asImageBitmap()?.also { cache.put(key, it) }
            }
        }
    }
    val ratio = bmp?.let { (it.width.toFloat() / it.height).coerceIn(0.4f, 2.2f) } ?: 1f
    Box(
        modifier
            .height(alto)
            .aspectRatio(ratio)
            .widthIn(max = alto * 2.2f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(b, contentDescription = stringResource(R.string.imagen_adjunta), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Imagen a pantalla completa: pellizcar para hacer zoom, doble toque alterna 1×/2,5×, un toque cierra. */
@Composable
fun VisorImagen(name: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val bmp by produceState<ImageBitmap?>(null, name) {
            value = withContext(Dispatchers.IO) { ImagePrep.miniatura(ImagePrep.file(ctx, name), 2048)?.asImageBitmap() }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onDismiss() },
                        onDoubleTap = {
                            scale = if (scale > 1f) 1f else 2.5f
                            offset = Offset.Zero
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val b = bmp
            if (b == null) {
                CircularProgressIndicator(color = Color.White)
            } else {
                Image(
                    b, contentDescription = stringResource(R.string.imagen),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer(
                        scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y,
                    ),
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cerrar), tint = Color.White)
            }
        }
    }
}
