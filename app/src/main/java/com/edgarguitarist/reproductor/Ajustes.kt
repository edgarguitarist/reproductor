package com.edgarguitarist.reproductor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaLibraryInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Preferencias de la app. Las lee también el reproductor. */
object Ajustes {
    private fun p(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    /** "auto" = idioma del teléfono, "no" = ninguno, o un código ("es", "en"…). */
    fun idiomaSubtitulos(ctx: Context): String = p(ctx).getString("idioma_subs", "auto")!!
    fun ponerIdiomaSubtitulos(ctx: Context, v: String) = p(ctx).edit().putString("idioma_subs", v).apply()

    /** Segundos que salta el doble toque. */
    fun salto(ctx: Context): Int = p(ctx).getInt("salto", 10)
    fun ponerSalto(ctx: Context, v: Int) = p(ctx).edit().putInt("salto", v).apply()

    fun mostrarImagenes(ctx: Context): Boolean = p(ctx).getBoolean("imagenes", true)
    fun ponerMostrarImagenes(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("imagenes", v).apply()
}

/** El código de idioma que el reproductor busca entre los subtítulos; null = no mostrar ninguno de entrada. */
fun idiomasPreferidos(ctx: Context): Set<String>? = when (val v = Ajustes.idiomaSubtitulos(ctx)) {
    "no" -> null
    "auto" -> java.util.Locale.getDefault().let { setOf(it.language, it.isO3Language) }
    else -> java.util.Locale(v).let { setOf(it.language, it.isO3Language) }
}

private val Naranja = Color(0xFFF97316)
private val Tarjeta = Color(0xFF1B1B20)
private val TextoSec = Color(0xFFA1A1AA)

@Composable
fun PantallaAjustes() {
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    var idioma by remember { mutableStateOf(Ajustes.idiomaSubtitulos(ctx)) }
    var salto by remember { mutableIntStateOf(Ajustes.salto(ctx)) }
    var imagenes by remember { mutableStateOf(Ajustes.mostrarImagenes(ctx)) }
    var cache by remember { mutableLongStateOf(-1) }
    var confirmar by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val dirMiniaturas = remember { File(ctx.cacheDir, "miniaturas") }
    LaunchedEffect(Unit) { cache = withContext(Dispatchers.IO) { dirMiniaturas.walk().filter { it.isFile }.sumOf { it.length() } } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Seccion("Subtítulos") {
            Text("Idioma que se muestra de entrada", color = TextoSec, fontSize = 13.sp)
            Opciones(listOf("auto" to "Del teléfono", "es" to "Español", "en" to "Inglés", "no" to "Ninguno"), idioma) {
                idioma = it; Ajustes.ponerIdiomaSubtitulos(ctx, it)
            }
        }
        Seccion("Reproductor") {
            Text("Doble toque a los lados salta", color = TextoSec, fontSize = 13.sp)
            Opciones(listOf(5, 10, 15, 30).map { it to "$it s" }, salto) { salto = it; Ajustes.ponerSalto(ctx, it) }
        }
        Seccion("Carpetas") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mostrar imágenes junto a los videos", Modifier.weight(1f))
                Switch(imagenes, { imagenes = it; Ajustes.ponerMostrarImagenes(ctx, it) })
            }
        }
        Seccion("Mantenimiento") {
            Accion("Borrar caché de miniaturas", if (cache < 0) "calculando…" else "%.1f MB".format(cache / 1048576.0)) {
                confirmar = "¿Borrar las miniaturas guardadas? Se vuelven a generar al abrir las carpetas." to {
                    alcance.launch { withContext(Dispatchers.IO) { dirMiniaturas.deleteRecursively() }; cache = 0; Toast.makeText(ctx, "Caché borrada", Toast.LENGTH_SHORT).show() }
                }
            }
            Accion("Borrar «Seguir viendo»", null) {
                confirmar = "¿Vaciar la lista de «Seguir viendo»?" to {
                    ctx.getSharedPreferences("historial", Context.MODE_PRIVATE).edit().clear().apply()
                    Toast.makeText(ctx, "Historial borrado", Toast.LENGTH_SHORT).show()
                }
            }
            Accion("Olvidar dónde quedó cada video", null) {
                confirmar = "¿Olvidar las posiciones guardadas? Los videos volverán a empezar desde el principio." to {
                    ctx.getSharedPreferences("posiciones", Context.MODE_PRIVATE).edit().clear().apply()
                    Toast.makeText(ctx, "Posiciones borradas", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    confirmar?.let { (texto, accion) ->
        AlertDialog(
            onDismissRequest = { confirmar = null },
            text = { Text(texto) },
            confirmButton = { TextButton(onClick = { confirmar = null; accion() }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { confirmar = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Seccion(titulo: String, contenido: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tarjeta).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(titulo, fontWeight = FontWeight.SemiBold, color = Naranja)
        contenido()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Opciones(opciones: List<Pair<T, String>>, actual: T, onElegir: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((v, texto) in opciones) FilterChip(actual == v, { onElegir(v) }, { Text(texto) })
    }
}

@Composable
private fun Accion(texto: String, detalle: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, Modifier.weight(1f))
        detalle?.let { Text(it, color = TextoSec, fontSize = 13.sp) }
    }
}

/** Pestaña Acerca de: quién la hizo, versión, datos técnicos, actualizaciones y librerías. */
@Composable
fun PantallaAcerca(onBuscarActualizacion: () -> Unit) {
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    var buscando by remember { mutableStateOf(false) }
    val pi = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }
    @Suppress("DEPRECATION")
    val codigo = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    fun abrir(url: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // El ícono de la app es adaptativo (Compose no lo dibuja): se arma con su figura sobre el fondo naranja.
            Box(Modifier.size(88.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFFEA580C)), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(88.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text("Reproductor", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text("Versión ${pi.versionName}", color = TextoSec)
            Spacer(Modifier.height(6.dp))
            Text("Hecha por Edgar · edgarguitarist", color = Naranja)
        }
        Seccion("La app") {
            Text(
                "Reproductor de audio, video e imágenes para el teléfono y las carpetas compartidas de la red (SMB), " +
                    "con subtítulos automáticos, copias entre el teléfono y la PC, y actualizaciones desde GitHub.",
                fontSize = 14.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !buscando, onClick = {
                    buscando = true
                    alcance.launch {
                        val n = Actualizador.buscar(ctx)
                        buscando = false
                        if (n == null) Toast.makeText(ctx, "Ya tienes la última versión (o no hay conexión).", Toast.LENGTH_LONG).show()
                        else onBuscarActualizacion()
                    }
                }) { Text(if (buscando) "Buscando…" else "Buscar actualización") }
                OutlinedButton(onClick = { abrir("https://github.com/edgarguitarist/reproductor") }) { Text("Código") }
            }
        }
        Seccion("Información de desarrollo") {
            for ((k, v) in listOf(
                "Versión" to "${pi.versionName} (código $codigo)",
                "Paquete" to ctx.packageName,
                "Dispositivo" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                "Motor de video" to "Media3 ${MediaLibraryInfo.VERSION}",
            )) Row {
                Text(k, color = TextoSec, modifier = Modifier.width(120.dp), fontSize = 14.sp)
                Text(v, fontSize = 14.sp, fontFamily = if (k == "Paquete") FontFamily.Monospace else null)
            }
            TextButton(onClick = { abrir("https://github.com/edgarguitarist/reproductor/releases") }) { Text("Ver todas las versiones") }
        }
        Seccion("Hecha con") {
            for ((nombre, licencia) in listOf(
                "AndroidX Media3 (ExoPlayer)" to "Apache 2.0",
                "Jetpack Compose y WorkManager" to "Apache 2.0",
                "smbj" to "Apache 2.0",
                "smbj-rpc (dcerpc)" to "BSD 3-Clause",
                "Bouncy Castle" to "Bouncy Castle (tipo MIT)",
            )) Row {
                Text(nombre, Modifier.weight(1f), fontSize = 14.sp)
                Text(licencia, color = TextoSec, fontSize = 13.sp)
            }
        }
    }
}
