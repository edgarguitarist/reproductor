package com.edgarguitarist.reproductor

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var vista: PlayerView
    private lateinit var player: ExoPlayer
    private var actual: Uri? = null
    private val posiciones by lazy { getSharedPreferences("posiciones", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        // Con el parseo "durante la extracción" (el defecto de Media3 1.5), saltar hacia adelante a mitad de
        // un subtítulo lo deja sin mostrar hasta el siguiente. El camino legacy carga el .srt entero y aguanta saltos.
        @Suppress("DEPRECATION")
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildTextRenderers(
                context: Context, output: TextOutput, outputLooper: Looper,
                extensionRendererMode: Int, out: ArrayList<Renderer>,
            ) { out.add(TextRenderer(output, outputLooper).apply { experimentalSetLegacyDecodingEnabled(true) }) }
        }
        @Suppress("DEPRECATION")
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory { Fuente(app) }.experimentalParseSubtitlesDuringExtraction(false))
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val causa = generateSequence(error as Throwable) { it.cause }.last().message
                Toast.makeText(this@PlayerActivity, "No se pudo reproducir: ${causa ?: error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        vista = PlayerView(this).apply {
            player = this@PlayerActivity.player
            keepScreenOn = true
            setShowSubtitleButton(true)
            setBackgroundColor(Color.BLACK)
        }
        setContentView(vista)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, vista).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        cargar(intent.data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        guardarPosicion()
        cargar(intent.data)
    }

    private fun cargar(uri: Uri?) {
        if (uri == null) return finish()
        actual = uri
        lifecycleScope.launch {
            val subs = if (uri.scheme == "smb") withContext(Dispatchers.IO) {
                runCatching { Smb.subtitulos(applicationContext, uri) }.getOrDefault(emptyList())
            } else emptyList()
            // Se muestra de entrada el del idioma del teléfono; si no hay, el primero (el que no tiene etiqueta).
            val idioma = java.util.Locale.getDefault()
            val elegido = subs.indexOfFirst { idiomaDe(it.second.etiqueta) in setOf(idioma.language, idioma.isO3Language) }.coerceAtLeast(0)
            val item = MediaItem.Builder().setUri(uri)
                .setSubtitleConfigurations(subs.mapIndexed { i, (u, s) ->
                    MediaItem.SubtitleConfiguration.Builder(u)
                        .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLabel(s.etiqueta ?: "Subtítulo")
                        .setLanguage(idiomaDe(s.etiqueta))
                        .setSelectionFlags(if (i == elegido) C.SELECTION_FLAG_DEFAULT else 0)
                        .build()
                })
                .build()
            if (subs.isNotEmpty()) Toast.makeText(this@PlayerActivity, "Subtítulos: ${subs.joinToString { it.second.archivo }}", Toast.LENGTH_SHORT).show()
            player.setMediaItem(item, posiciones.getLong(uri.toString(), 0))
            player.prepare()
            player.play()
        }
    }

    /** Retoma donde quedó, salvo que ya casi haya terminado. */
    private fun guardarPosicion() {
        val clave = actual?.toString() ?: return
        val dur = player.duration
        val pos = player.currentPosition
        posiciones.edit().apply {
            if (dur != C.TIME_UNSET && pos > dur - 10_000) remove(clave) else putLong(clave, pos)
        }.apply()
    }

    override fun onStop() {
        super.onStop()
        guardarPosicion()
        player.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player.release()
    }
}
