package ar.com.mt0.midoc

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import ar.com.mt0.midoc.ui.ChatScreen
import ar.com.mt0.midoc.ui.MiDocTheme

class MainActivity : ComponentActivity() {

    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Solo en builds de depuración: `am start ... --ez acerca true` / `--ez huevo true` (capturas por ADB).
        val acercaInicial = BuildConfig.DEBUG && intent.getBooleanExtra("acerca", false)
        setContent {
            MiDocTheme { ChatScreen(vm, acercaInicial) }
        }
        if (savedInstanceState == null) {
            manejar(intent)
            if (BuildConfig.DEBUG && intent.getBooleanExtra("huevo", false)) EasterEgg.mostrar(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        manejar(intent)
        if (BuildConfig.DEBUG && intent.getBooleanExtra("huevo", false)) EasterEgg.mostrar(this)
    }

    /**
     * "Compartir con MiDoc" desde otra app: el permiso sobre la URI es temporal, así que la imagen se copia ya
     * (ImagePrep la decodifica y la guarda en files/imagenes/).
     */
    private fun manejar(i: Intent) {
        when (i.action) {
            Intent.ACTION_SEND ->
                IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.let { vm.adjuntar(listOf(it)) }
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.let { vm.adjuntar(it) }
        }
        // Depuración por ADB (solo debug): probar la app de punta a punta sin tocar el teléfono.
        //   adb shell am start -n ar.com.mt0.midoc/.MainActivity --es adjuntar bench/rx.jpg \
        //       --es preguntar "Radiografía de tórax…" [--ez razonar true] [--el chat 4]
        // Las rutas de --es adjuntar (separadas por coma) son relativas a files/.
        if (BuildConfig.DEBUG && (i.hasExtra("preguntar") || i.hasExtra("adjuntar"))) {
            vm.debug(
                ChatViewModel.Debug(
                    adjuntar = i.getStringExtra("adjuntar")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                        ?: emptyList(),
                    preguntar = i.getStringExtra("preguntar"),
                    razonar = if (i.hasExtra("razonar")) i.getBooleanExtra("razonar", false) else null,
                    chat = if (i.hasExtra("chat")) i.getLongExtra("chat", -1) else null,
                )
            )
            i.removeExtra("preguntar")
            i.removeExtra("adjuntar")
        }
    }
}
