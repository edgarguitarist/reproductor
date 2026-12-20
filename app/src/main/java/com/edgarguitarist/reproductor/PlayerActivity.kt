package com.edgarguitarist.reproductor

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Handler
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.GestureDetector
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.content.res.ColorStateList
import androidx.core.view.ViewCompat
import androidx.core.view.updatePadding
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.ui.AspectRatioFrameLayout
import kotlin.math.abs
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
    private lateinit var barra: View
    private lateinit var titulo: TextView
    private lateinit var indicador: LinearLayout
    private lateinit var textoInd: TextView
    private lateinit var barraInd: ProgressBar
    private lateinit var candado: ImageButton
    private val handler = Handler(Looper.getMainLooper())
    private val ocultarInd = Runnable { indicador.visibility = View.GONE }
    private val ocultarCandado = Runnable { candado.visibility = View.GONE }
    private var bloqueado = false
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val modos = intArrayOf(AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_ZOOM, AspectRatioFrameLayout.RESIZE_MODE_FILL)
    private val nombresModo = arrayOf("Ajustar", "Llenar (recortar)", "Estirar")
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
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                // Solo audio: orientación libre.
                if (!tracks.isEmpty && !tracks.containsType(C.TRACK_TYPE_VIDEO)) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                requestedOrientation = if (size.height > size.width) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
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
            setControllerHideOnTouch(false)
        }
        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        raiz.addView(vista, FrameLayout.LayoutParams(-1, -1))
        armarSuperposiciones(raiz)
        armarGestos()
        setContentView(raiz)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, vista).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        cargar(intent.data)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun boton(icono: Int, desc: String, fondo: Boolean = false, accion: () -> Unit) = ImageButton(this).apply {
        setImageResource(icono)
        contentDescription = desc
        if (fondo) setBackgroundResource(R.drawable.player_circle_bg) else setBackgroundColor(Color.TRANSPARENT)
        setColorFilter(Color.WHITE)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { accion() }
    }

    private fun armarSuperposiciones(raiz: FrameLayout) {
        titulo = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        barra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.player_bar_bg)
            setPadding(dp(8), dp(8), dp(8), dp(24))
            addView(boton(R.drawable.ic_player_back, "Atrás") { finish() }, dp(44), dp(44))
            addView(titulo, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(boton(R.drawable.ic_player_aspect, "Relación de aspecto") { ciclarAspecto() }, dp(44), dp(44))
            addView(boton(R.drawable.ic_player_rotate, "Rotar") { rotar() }, dp(44), dp(44))
            addView(boton(R.drawable.ic_player_lock, "Bloquear") { bloquear(true) }, dp(44), dp(44))
        }
        raiz.addView(barra, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        // Que la barra no quede bajo la muesca de la cámara.
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { _, ins ->
            val i = ins.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.systemBars())
            barra.updatePadding(left = dp(8) + i.left, right = dp(8) + i.right, top = dp(8) + i.top)
            ins
        }
        textoInd = TextView(this).apply { setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.CENTER }
        barraInd = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = ColorStateList.valueOf(Color.WHITE)
        }
        indicador = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.player_chip_bg)
            setPadding(dp(24), dp(16), dp(24), dp(16))
            visibility = View.GONE
            addView(textoInd)
            addView(barraInd, LinearLayout.LayoutParams(dp(160), dp(6)).apply { topMargin = dp(10) })
        }
        raiz.addView(indicador, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        candado = boton(R.drawable.ic_player_unlock, "Desbloquear", fondo = true) { bloquear(false) }.apply { visibility = View.GONE }
        raiz.addView(candado, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(32) })
        vista.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
            barra.visibility = if (bloqueado) View.GONE else v
        })
    }

    private fun mostrarInd(texto: String, progreso: Int? = null) {
        textoInd.text = texto
        barraInd.visibility = if (progreso == null) View.GONE else View.VISIBLE
        progreso?.let { barraInd.progress = it }
        indicador.visibility = View.VISIBLE
        handler.removeCallbacks(ocultarInd)
        handler.postDelayed(ocultarInd, 800)
    }

    private fun ciclarAspecto() {
        val i = (modos.indexOf(vista.resizeMode) + 1) % modos.size
        vista.resizeMode = modos[i]
        mostrarInd(nombresModo[i])
    }

    private fun rotar() {
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun bloquear(si: Boolean) {
        bloqueado = si
        handler.removeCallbacks(ocultarCandado)
        if (si) {
            vista.hideController(); vista.useController = false
            barra.visibility = View.GONE
            candado.visibility = View.GONE
        } else {
            vista.useController = true; vista.showController()
            candado.visibility = View.GONE
        }
    }

    private fun tiempo(ms: Long): String {
        val t = abs(ms) / 1000
        val h = t / 3600; val m = t % 3600 / 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun armarGestos() {
        val margen = dp(40)
        var modo = 0 // 0 sin decidir, 1 volumen, 2 brillo, 3 buscar
        var inicio = 0f
        var objetivo = -1L
        var ignorar = false

        fun saltar(ms: Long) {
            val dur = if (player.duration == C.TIME_UNSET) Long.MAX_VALUE else player.duration
            player.seekTo((player.currentPosition + ms).coerceIn(0, dur))
            mostrarInd(if (ms > 0) "+${ms / 1000} s" else "−${-ms / 1000} s")
        }

        val escala = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            var acum = 1f
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean { acum = 1f; return true }
            override fun onScale(d: ScaleGestureDetector): Boolean { acum *= d.scaleFactor; return true }
            override fun onScaleEnd(d: ScaleGestureDetector) {
                if (acum > 1.1f || acum < 0.9f) {
                    val i = if (acum > 1f) 1 else 0
                    vista.resizeMode = modos[i]; mostrarInd(nombresModo[i])
                }
            }
        })
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (vista.isControllerFullyVisible) vista.hideController() else vista.showController()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val t = vista.width / 3f
                if (e.x < t) saltar(-10_000) else if (e.x > 2 * t) saltar(10_000)
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (e1 == null || escala.isInProgress || ignorar) return false
                val tx = e2.x - e1.x; val ty = e2.y - e1.y
                if (modo == 0) {
                    if (abs(tx) < dp(12) && abs(ty) < dp(12)) return true
                    modo = if (abs(tx) > abs(ty)) 3 else if (e1.x > vista.width / 2f) 1 else 2
                    inicio = when (modo) {
                        1 -> audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        2 -> window.attributes.screenBrightness.takeIf { it >= 0 } ?: runCatching {
                            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                        }.getOrDefault(0.5f)
                        else -> 0f
                    }
                }
                val frac = -ty / (vista.height * 0.7f) // arrastrar todo el alto útil = rango completo
                when (modo) {
                    1 -> {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val v = (inicio + frac * max).coerceIn(0f, max.toFloat())
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.toInt(), 0)
                        mostrarInd("Volumen ${v.toInt()}/$max", (v * 100 / max).toInt())
                    }
                    2 -> {
                        val b = (inicio + frac).coerceIn(0.01f, 1f)
                        window.attributes = window.attributes.apply { screenBrightness = b }
                        mostrarInd("Brillo ${(b * 100).toInt()}%", (b * 100).toInt())
                    }
                    3 -> {
                        val dur = player.duration
                        if (dur == C.TIME_UNSET) return true
                        // Todo el ancho = 90 s, con tope a 1/3 de la duración en videos cortos.
                        val delta = (tx / vista.width * minOf(90_000L, maxOf(dur / 3, 10_000L))).toLong()
                        objetivo = (player.currentPosition + delta).coerceIn(0, dur)
                        val d = objetivo - player.currentPosition
                        mostrarInd("${if (d < 0) "−" else "+"}${tiempo(d)} / ${tiempo(dur)}\n${tiempo(objetivo)}")
                    }
                }
                return true
            }
        })
        detector.setIsLongpressEnabled(false)

        vista.setOnTouchListener { v, ev ->
            if (bloqueado) {
                if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    candado.visibility = View.VISIBLE
                    handler.removeCallbacks(ocultarCandado); handler.postDelayed(ocultarCandado, 2000)
                }
                return@setOnTouchListener true
            }
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                // Cerca de los bordes Android abre sus barras: no se toma el gesto.
                if (ev.y < margen || ev.y > v.height - margen) return@setOnTouchListener false
                modo = 0; objetivo = -1; ignorar = false
            }
            escala.onTouchEvent(ev)
            if (escala.isInProgress) ignorar = true
            detector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (modo == 3 && objetivo >= 0 && ev.actionMasked == MotionEvent.ACTION_UP && !ignorar) player.seekTo(objetivo)
                modo = 0; objetivo = -1
            }
            true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        guardarPosicion()
        cargar(intent.data)
    }

    private fun cargar(uri: Uri?) {
        if (uri == null) return finish()
        actual = uri
        titulo.text = (uri.lastPathSegment ?: "").substringAfterLast('/').let { n -> if (n.lastIndexOf('.') > 0) n.substringBeforeLast('.') else n }
        lifecycleScope.launch {
            val subs = withContext(Dispatchers.IO) {
                runCatching { subtitulosJunto(applicationContext, uri) }.getOrDefault(emptyList())
            }
            // Se muestra de entrada el del idioma del teléfono; si no hay, el primero (el que no tiene etiqueta).
            val idioma = java.util.Locale.getDefault()
            val elegido = subs.indexOfFirst { idiomaDe(it.second.etiqueta) in setOf(idioma.language, idioma.isO3Language) }.coerceAtLeast(0)
            val item = MediaItem.Builder().setUri(uri)
                .setSubtitleConfigurations(subs.mapIndexed { i, (u, s) ->
                    MediaItem.SubtitleConfiguration.Builder(u)
                        .setMimeType(when (s.formato) {
                            "ass", "ssa" -> MimeTypes.TEXT_SSA
                            "vtt" -> MimeTypes.TEXT_VTT
                            else -> MimeTypes.APPLICATION_SUBRIP
                        })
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
