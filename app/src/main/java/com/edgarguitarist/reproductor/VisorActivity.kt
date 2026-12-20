package com.edgarguitarist.reproductor

import android.content.Context
import android.graphics.Color as AColor
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Visor de imágenes a pantalla completa.
 * Intent: data = imagen elegida (file://, smb://, content://); extra [EXTRA_LISTA] = ArrayList<String> con las URIs
 * de todas las imágenes de la carpeta, en orden (si falta, solo la de data).
 */
class VisorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val elegida = intent.data?.toString()
        val lista = (intent.getStringArrayListExtra(EXTRA_LISTA) ?: arrayListOf()).toMutableList()
        if (elegida != null && elegida !in lista) lista.add(0, elegida)
        if (lista.isEmpty()) { finish(); return }
        val inicio = elegida?.let { lista.indexOf(it) }?.coerceAtLeast(0) ?: 0

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(AColor.BLACK))
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val lado = resources.displayMetrics.run { max(widthPixels, heightPixels) } * 2

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Visor(lista, inicio, lado) { finish() }
            }
        }
    }

    companion object {
        const val EXTRA_LISTA = "lista"
    }
}

@Composable
private fun Visor(lista: List<String>, inicio: Int, lado: Int, alSalir: () -> Unit) {
    val pager = rememberPagerState(inicio) { lista.size }
    var barra by remember { mutableStateOf(true) }
    var zoomActivo by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomActivo, key = { lista[it] }) { i ->
            val activa = pager.currentPage == i
            Pagina(lista[i], activa, lado, { barra = !barra }) { if (activa) zoomActivo = it }
        }
        AnimatedVisibility(barra, Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(alSalir) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Color.White) }
                Text(
                    nombreDe(lista[pager.currentPage]), Modifier.weight(1f), color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("${pager.currentPage + 1} / ${lista.size}", Modifier.padding(horizontal = 12.dp), color = Color.White)
            }
        }
    }
}

private fun nombreDe(s: String) = Uri.parse(s).lastPathSegment ?: s

@Composable
private fun Pagina(uri: String, activa: Boolean, lado: Int, alTocar: () -> Unit, alZoom: (Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var drawable by remember(uri) { mutableStateOf<Drawable?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    LaunchedEffect(uri) {
        try {
            drawable = cargar(ctx, uri, lado)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // incluye OutOfMemoryError: se muestra el aviso en vez de cerrar la app
            error = "No se pudo abrir la imagen" + (e.message?.let { ": $it" } ?: "")
        }
    }

    var escala by remember { mutableFloatStateOf(1f) }
    var desp by remember { mutableStateOf(Offset.Zero) }
    var tam by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(activa) { if (!activa) { escala = 1f; desp = Offset.Zero } }
    LaunchedEffect(escala, activa) { alZoom(escala > 1.01f) }

    fun limitar(o: Offset, s: Float) = Offset(
        o.x.coerceIn(-tam.width * (s - 1) / 2, tam.width * (s - 1) / 2),
        o.y.coerceIn(-tam.height * (s - 1) / 2, tam.height * (s - 1) / 2),
    )

    Box(
        Modifier.fillMaxSize().onSizeChanged { tam = it }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { alTocar() }, onDoubleTap = { p ->
                    if (escala > 1.01f) { escala = 1f; desp = Offset.Zero }
                    else {
                        escala = 2.5f
                        val c = p - Offset(size.width / 2f, size.height / 2f)
                        desp = limitar(c * -(escala - 1), escala)
                    }
                })
            }
            .pointerInput(Unit) {
                // Solo consume con 2 dedos o con zoom: a 1x el gesto sigue al pager.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        if (ev.changes.none { it.isConsumed } && (ev.changes.size > 1 || escala > 1.01f)) {
                            val nueva = (escala * ev.calculateZoom()).coerceIn(1f, 6f)
                            desp = limitar(desp + ev.calculatePan(), nueva)
                            escala = nueva
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (escala <= 1.01f) { escala = 1f; desp = Offset.Zero }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val d = drawable
        when {
            d != null -> {
                DisposableEffect(d) {
                    (d as? Animatable)?.start()
                    onDispose { (d as? Animatable)?.stop() }
                }
                LaunchedEffect(activa) { (d as? Animatable)?.let { if (activa) it.start() else it.stop() } }
                AndroidView(
                    factory = { c -> ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                    update = { it.setImageDrawable(d) },
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = escala; scaleY = escala; translationX = desp.x; translationY = desp.y
                    },
                )
            }
            error != null -> Text(error!!, Modifier.padding(24.dp), color = Color.White)
            else -> CircularProgressIndicator(color = Color(0xFFF97316))
        }
    }
}

/** Decodifica la imagen (animada incluida) con el lado mayor limitado a [lado] px para no agotar la memoria. */
private suspend fun cargar(ctx: Context, s: String, lado: Int): Drawable = withContext(Dispatchers.IO) {
    val uri = Uri.parse(s)
    val fuente = when (uri.scheme) {
        "smb" -> {
            val bytes = Smb.conReconexion { val (share, ruta) = Smb.ubicar(ctx, uri); Smb.abrirArchivo(share, ruta).use { f ->
                val total = f.fileInformation.standardInformation.endOfFile.toInt()
                val maxLectura = share.treeConnect.session.connection.negotiatedProtocol.maxReadSize
                val b = ByteArray(total)
                var leido = 0
                while (leido < total) {
                    val n = f.read(b, leido.toLong(), leido, minOf(maxLectura, total - leido))
                    if (n <= 0) break
                    leido += n
                }
                if (leido < total) b.copyOf(leido) else b
            } }
            ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        }
        "file" -> ImageDecoder.createSource(java.io.File(uri.path!!))
        else -> ImageDecoder.createSource(ctx.contentResolver, uri)
    }
    ImageDecoder.decodeDrawable(fuente) { dec, info, _ ->
        val w = info.size.width
        val h = info.size.height
        val m = max(w, h)
        if (m > lado) {
            val f = lado.toFloat() / m
            dec.setTargetSize(max(1, (w * f).roundToInt()), max(1, (h * f).roundToInt()))
        }
    }
}
