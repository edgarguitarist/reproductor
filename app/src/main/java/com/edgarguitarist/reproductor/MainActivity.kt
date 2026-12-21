@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.edgarguitarist.reproductor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ArrowUpward
import android.widget.Toast
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Naranja = Color(0xFFF97316)
private val Fondo = Color(0xFF0E0E10)
private val Tarjeta = Color(0xFF1B1B20)
private val TextoSec = Color(0xFFA1A1AA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Naranja, onPrimary = Color.Black, background = Fondo, surface = Fondo,
                    surfaceVariant = Tarjeta, surfaceContainer = Color(0xFF151518), secondaryContainer = Color(0xFF3A2313),
                    onSecondaryContainer = Naranja,
                )
            ) { Surface(Modifier.fillMaxSize()) { Inicio() } }
        }
    }
}

/** [lista]: la carpeta en el orden de la pantalla; el reproductor sigue ese orden al pasar al siguiente. */
fun reproducir(ctx: Context, uri: Uri, lista: List<Uri> = listOf(uri)) {
    Historial.anotar(ctx, uri)
    ctx.startActivity(
        Intent(ctx, PlayerActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putStringArrayListExtra("lista", ArrayList(lista.map(Uri::toString)))
    )
}

private fun nombreDe(uri: Uri) = Uri.decode(uri.lastPathSegment ?: "").substringAfterLast('/')

/** Abre lo elegido con lo que corresponde (imágenes al visor, audio y video al reproductor) con la lista de su mismo tipo. */
private fun abrir(ctx: Context, elegido: Uri, carpeta: List<Uri>) {
    if (esImagen(nombreDe(elegido))) {
        Visitas.sumar(ctx, elegido.toString())
        ctx.startActivity(
            Intent(ctx, VisorActivity::class.java).setData(elegido)
                .putStringArrayListExtra("lista", ArrayList(carpeta.filter { esImagen(nombreDe(it)) }.map(Uri::toString)))
        )
    }
    else {
        // Lo que sigue es del mismo tipo: tras un video, otro video; tras un audio, otro audio.
        val video = esVideo(nombreDe(elegido))
        val misma = carpeta.filter { nombreDe(it).let { n -> esReproducible(n) && esVideo(n) == video } }
        // La lista viaja por un Intent (tope ~1 MB): en "Todos los archivos" se manda una ventana alrededor del elegido.
        val i = misma.indexOf(elegido).coerceAtLeast(0)
        val desde = maxOf(0, i - 100)
        reproducir(ctx, elegido, misma.subList(desde, minOf(misma.size, desde + 800)))
    }
}

private fun legible(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "${bytes / 1024} KB"
}

private fun tiempo(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Dónde se está mirando dentro de un equipo de red. share vacío = la lista de carpetas compartidas. */
private data class UbicacionRed(val servidor: Servidor, val share: String, val ruta: String) {
    val titulo get() = listOf("\\\\" + servidor.host, share, ruta.replace('/', '\\')).filter { it.isNotEmpty() }.joinToString("\\")
    fun arriba(): UbicacionRed? = when {
        ruta.isNotEmpty() -> copy(ruta = ruta.substringBeforeLast('/', ""))
        share.isNotEmpty() && servidor.share.isEmpty() -> copy(share = "")
        else -> null
    }
    fun entrar(nombre: String) = if (share.isEmpty()) copy(share = nombre) else copy(ruta = if (ruta.isEmpty()) nombre else "$ruta/$nombre")
    fun uri(nombre: String) = Smb.uri(servidor.host, share, "$ruta/$nombre")
}

private enum class Pestana { LOCAL, RED, TRANSFERENCIAS, AJUSTES, ACERCA }

/** Acciones de la barra de selección; la pantalla que lista los archivos las ejecuta. */
private enum class Cmd { TODO, COPIAR, MOVER, ELIMINAR, RENOMBRAR, COMPARTIR, VISTO, NO_VISTO }

/** Selección compartida entre la barra superior y la pantalla de archivos. Las claves son la ruta (local) o el nombre (red). */
private class Sel(val marcados: Set<String>, val cambiar: (Set<String>) -> Unit, val cmd: Cmd?, val hecho: () -> Unit, val total: (Int) -> Unit) {
    val activa get() = marcados.isNotEmpty()
    fun alternar(k: String) = cambiar(if (k in marcados) marcados - k else marcados + k)
}

private fun descripcion(nombres: List<String>) = if (nombres.size == 1) "«${nombres[0]}»" else "${nombres.size} elementos"

/** Corre [op] por cada elemento (en IO) y devuelve los errores, cada uno con el nombre del elemento. */
private suspend fun <T> lote(items: List<T>, nombre: (T) -> String, op: suspend (T) -> String?): List<String> = withContext(Dispatchers.IO) {
    items.mapNotNull { i -> runCatching { op(i) }.getOrElse { it.message ?: "error" }?.let { "«${nombre(i)}»: $it" } }
}

/** Sin errores, un aviso corto; con errores, un diálogo con la lista. */
private fun avisar(ctx: Context, aviso: (String) -> Unit, accion: String, total: Int, errores: List<String>) {
    val texto = "$accion: ${total - errores.size} de $total"
    if (errores.isEmpty()) Toast.makeText(ctx, texto, Toast.LENGTH_LONG).show() else aviso(texto + "\n\n" + errores.joinToString("\n"))
}

private class ItemLocal(val ruta: String, val nombre: String, val carpeta: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Inicio() {
    val ctx = LocalContext.current
    var pestana by rememberSaveable { mutableStateOf(Pestana.LOCAL) }
    var vista by remember { mutableStateOf(VistaPrefs.leer(ctx)) }
    var panel by remember { mutableStateOf(false) }
    val raizArbol = remember { android.os.Environment.getExternalStorageDirectory().path }
    var rutaArbol by remember { mutableStateOf(raizArbol) }
    var carpeta by remember { mutableStateOf<CarpetaLocal?>(null) }
    var red by remember { mutableStateOf<UbicacionRed?>(null) }
    var servidores by remember { mutableStateOf(Servidores.leer(ctx)) }
    var editando by remember { mutableStateOf<Servidor?>(null) }
    var nuevo by remember { mutableStateOf(false) }
    var pidiendoUrl by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var revisarActualizacion by remember { mutableIntStateOf(0) }
    var marca by remember { mutableIntStateOf(0) } // sube al volver del reproductor: refresca progreso e historial
    LifecycleResumeEffect(Unit) { marca++; onPauseOrDispose { } }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> reproducir(ctx, u) } }
    var seleccion by remember { mutableStateOf(emptySet<String>()) }
    var cmd by remember { mutableStateOf<Cmd?>(null) }
    var totalSel by remember { mutableIntStateOf(0) }
    var menuSel by remember { mutableStateOf(false) }
    LaunchedEffect(pestana, carpeta, red, rutaArbol, vista.modo) { seleccion = emptySet() }
    val sel = Sel(seleccion, { seleccion = it }, cmd, { cmd = null }, { totalSel = it })
    val enSel = seleccion.isNotEmpty() && (pestana == Pestana.LOCAL || pestana == Pestana.RED)

    val atras: (() -> Unit)? = when {
        enSel -> { { seleccion = emptySet() } }
        pestana == Pestana.LOCAL && vista.modo == ModoVista.CARPETAS && carpeta != null -> { { carpeta = null } }
        pestana == Pestana.LOCAL && vista.modo == ModoVista.ARBOL && rutaArbol != raizArbol -> { { rutaArbol = rutaArbol.substringBeforeLast('/').ifEmpty { raizArbol } } }
        pestana == Pestana.RED && red != null -> { { red = red!!.arriba() } }
        else -> null
    }
    BackHandler(enabled = atras != null) { atras?.invoke() }
    key(revisarActualizacion) { AvisoActualizacion() }

    Scaffold(
        containerColor = Fondo,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Fondo),
                navigationIcon = {
                    atras?.let {
                        IconButton(onClick = it) { if (enSel) Icon(Icons.Filled.Close, "Salir de la selección") else Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                    }
                },
                title = {
                    val t = if (enSel) (if (seleccion.size == 1) "1 seleccionado" else "${seleccion.size} seleccionados") else when (pestana) {
                        Pestana.LOCAL -> when (vista.modo) {
                            ModoVista.CARPETAS -> carpeta?.nombre ?: "Carpetas"
                            ModoVista.TODOS -> "Todos los archivos"
                            ModoVista.ARBOL -> if (rutaArbol == raizArbol) "Teléfono" else rutaArbol.substringAfterLast('/')
                        }
                        Pestana.RED -> red?.titulo ?: "Red"
                        Pestana.TRANSFERENCIAS -> "Transferencias"
                        Pestana.AJUSTES -> "Ajustes"
                        Pestana.ACERCA -> "Acerca de"
                    }
                    Text(t, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                },
                actions = {
                    if (enSel) {
                        val todos = totalSel > 0 && seleccion.size >= totalSel
                        IconButton(onClick = { cmd = Cmd.TODO }) {
                            Icon(if (todos) Icons.Filled.Deselect else Icons.Filled.SelectAll, if (todos) "Desmarcar todo" else "Seleccionar todo")
                        }
                        Box {
                            IconButton(onClick = { menuSel = true }) { Icon(Icons.Filled.MoreVert, "Acciones") }
                            DropdownMenu(menuSel, { menuSel = false }) {
                                @Composable fun item(texto: String, c: Cmd) = DropdownMenuItem({ Text(texto) }, { menuSel = false; cmd = c })
                                item(if (pestana == Pestana.LOCAL) "Copiar a la PC…" else "Copiar al teléfono…", Cmd.COPIAR)
                                item("Mover a…", Cmd.MOVER)
                                item("Eliminar", Cmd.ELIMINAR)
                                if (seleccion.size == 1) item("Renombrar…", Cmd.RENOMBRAR)
                                if (pestana == Pestana.LOCAL && carpeta != null) item("Compartir", Cmd.COMPARTIR)
                                item("Marcar como visto", Cmd.VISTO)
                                item("Marcar como no visto", Cmd.NO_VISTO)
                            }
                        }
                        return@TopAppBar
                    }
                    val explorando = pestana == Pestana.LOCAL || pestana == Pestana.RED
                    if (explorando) IconButton(onClick = { vista = vista.copy(imagenes = Ajustes.mostrarImagenes(ctx)); panel = true }) {
                        Icon(Icons.Filled.Tune, "Vista")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Abrir archivo…") }, { menu = false; elegir.launch(arrayOf("video/*", "audio/*")) })
                            DropdownMenuItem({ Text("Abrir URL…") }, { menu = false; pidiendoUrl = true })
                            DropdownMenuItem({ Text("Agregar equipo de red…") }, { menu = false; nuevo = true })
                        }
                    }
                },
            )
        },
        bottomBar = {
            val activas = transferenciasActivas()
            NavigationBar(containerColor = Color(0xFF151518)) {
                @Composable
                fun Item(p: Pestana, icono: ImageVector, texto: String, insignia: Int = 0) = NavigationBarItem(
                    pestana == p, { pestana = p },
                    { BadgedBox(badge = { if (insignia > 0) Badge { Text("$insignia") } }) { Icon(icono, null) } },
                    label = { Text(texto, maxLines = 1, fontSize = 10.sp, softWrap = false) },
                )
                Item(Pestana.LOCAL, Icons.Filled.PhoneAndroid, "Local")
                Item(Pestana.RED, Icons.Filled.Lan, "Red")
                Item(Pestana.TRANSFERENCIAS, Icons.Filled.SwapVert, "Copias", activas)
                Item(Pestana.AJUSTES, Icons.Filled.Settings, "Ajustes")
                Item(Pestana.ACERCA, Icons.Filled.Info, "Acerca de")
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (pestana) {
                Pestana.TRANSFERENCIAS -> PantallaTransferencias()
                Pestana.AJUSTES -> PantallaAjustes()
                Pestana.ACERCA -> PantallaAcerca { Actualizador.olvidarOmision(ctx); revisarActualizacion++ }
                Pestana.LOCAL -> PantallaLocal(carpeta, vista, rutaArbol, marca, sel, onCarpeta = { carpeta = it }, onArbol = { rutaArbol = it })
                Pestana.RED -> {
                    val u = red
                    if (u == null) Equipos(servidores, marca, onAbrir = { red = UbicacionRed(it, it.share, "") }, onCarpeta = { red = it }, onEditar = { editando = it }, onNuevo = { nuevo = true })
                    else Navegador(u, vista, marca, sel) { red = it }
                }
            }
        }
    }

    if (panel) PanelVista(
        vista, local = pestana == Pestana.LOCAL, red = pestana == Pestana.RED, onCancelar = { panel = false },
        onHecho = { n ->
            panel = false
            if (n.modo != vista.modo) { carpeta = null; rutaArbol = raizArbol }
            VistaPrefs.guardar(ctx, n); vista = n
        },
    )
    if (nuevo || editando != null) DialogoServidor(
        inicial = editando,
        onGuardar = { s ->
            servidores = servidores.filter { it != editando } + s
            Servidores.guardar(ctx, servidores); nuevo = false; editando = null; pestana = Pestana.RED
        },
        onBorrar = editando?.let { e -> { servidores = servidores - e; Servidores.guardar(ctx, servidores); editando = null } },
        onCerrar = { nuevo = false; editando = null },
    )
    if (pidiendoUrl) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pidiendoUrl = false },
            title = { Text("Abrir URL") },
            text = { OutlinedTextField(url, { url = it }, label = { Text("http://…") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { pidiendoUrl = false; reproducir(ctx, Uri.parse(url.trim())) }, enabled = url.isNotBlank()) { Text("Abrir") } },
        )
    }
}

// ---------- Local ----------

@Composable
private fun PantallaLocal(
    carpetaElegida: CarpetaLocal?, vista: Vista, rutaArbol: String, marca: Int, sel: Sel, onCarpeta: (CarpetaLocal?) -> Unit, onArbol: (String) -> Unit,
) {
    val ctx = LocalContext.current
    var permiso by remember { mutableStateOf(Local.tienePermiso(ctx)) }
    var carpetas by remember { mutableStateOf<List<CarpetaLocal>?>(null) }
    var recarga by remember { mutableIntStateOf(0) }
    var dialogo by remember { mutableStateOf<Cmd?>(null) }
    var objetivo by remember { mutableStateOf(emptyList<ItemLocal>()) }
    var refrescoVistos by remember { mutableIntStateOf(0) }
    var aviso by remember { mutableStateOf<String?>(null) }
    val pedirNotificaciones = rememberPedirNotificaciones()
    val alcance = rememberCoroutineScope() // con la pantalla, no con el diálogo: cerrarlo no debe cancelar el refresco
    val pedirViejo = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permiso = it }
    LifecycleResumeEffect(Unit) { permiso = Local.tienePermiso(ctx); onPauseOrDispose { } }
    LaunchedEffect(permiso, marca, recarga, vista.imagenes) {
        if (permiso) carpetas = withContext(Dispatchers.IO) {
            val conImagenes = Ajustes.mostrarImagenes(ctx)
            runCatching { Local.carpetas(ctx) }.getOrDefault(emptyList())
                .map { c -> if (conImagenes) c else c.copy(medios = c.medios.filter { !it.imagen }) }.filter { it.medios.isNotEmpty() }
        }
    }

    if (!permiso) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.FolderOpen, null, Modifier.size(72.dp), tint = Naranja)
            Spacer(Modifier.height(16.dp))
            Text("Para ver los videos del teléfono y cargar sus subtítulos, la app necesita acceso a los archivos.", color = TextoSec)
            Spacer(Modifier.height(20.dp))
            Button(onClick = {
                val i = Local.intentPermiso(ctx)
                if (i != null) ctx.startActivity(i) else pedirViejo.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            }) { Text("Permitir acceso") }
        }
        return
    }

    val orden = vista.orden
    val cuadricula = vista.cuadricula
    val campos = vista.campos
    val modo = vista.modo
    val lista = carpetas?.ordenadoPor(orden, { it.nombre }, { it.modificado }, { it.tamano }, { it.duracion }, ruta = { it.ruta })
    val historial = remember(marca) { Historial.leer(ctx) }
    if (lista == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    // Tras mover o volver del reproductor la lista se recarga: se busca la misma carpeta con sus datos nuevos.
    val carpeta = if (modo != ModoVista.CARPETAS) null else carpetaElegida?.let { e -> lista.find { it.ruta == e.ruta } ?: e.copy(medios = emptyList()) }
    val todosMedios = remember(carpetas) { carpetas.orEmpty().flatMap { it.medios } }
    val raizLista = modo == ModoVista.CARPETAS && carpeta == null
    // Árbol: las subcarpetas de la ruta actual salen de las rutas de MediaStore, sin recorrer el disco.
    val hijos = remember(todosMedios, rutaArbol, modo) { if (modo == ModoVista.ARBOL) hijosArbol(todosMedios, rutaArbol) else null }
    val subs = remember(hijos, orden) {
        hijos?.first.orEmpty().ordenadoPor(orden, { it.nombre }, { it.modificado }, { it.tamano }, { it.duracion }, ruta = { it.ruta })
    }
    val medios = remember(todosMedios, hijos, carpeta, modo, orden, marca, refrescoVistos) {
        when (modo) {
            ModoVista.CARPETAS -> carpeta?.medios.orEmpty()
            ModoVista.TODOS -> todosMedios
            ModoVista.ARBOL -> hijos?.second.orEmpty()
        }.ordenarMedios(ctx, orden)
    }
    val items = if (raizLista) lista.map { ItemLocal(it.ruta, it.nombre, true) }
    else subs.map { ItemLocal(it.ruta, it.nombre, true) } + medios.map { ItemLocal(it.ruta, it.nombre, false) }
    SideEffect { sel.total(items.size) }
    LaunchedEffect(sel.cmd) {
        val c = sel.cmd ?: return@LaunchedEffect
        sel.hecho()
        if (c == Cmd.TODO) { sel.cambiar(if (sel.marcados.size >= items.size) emptySet() else items.map { it.ruta }.toSet()); return@LaunchedEffect }
        val elegidos = items.filter { it.ruta in sel.marcados }
        if (elegidos.isEmpty()) return@LaunchedEffect
        if (c == Cmd.COMPARTIR) compartir(ctx, elegidos.filter { !it.carpeta }.map { java.io.File(it.ruta) })
        else if (c == Cmd.VISTO || c == Cmd.NO_VISTO) {
            // En la lista de carpetas se marca todo lo reproducible de adentro (en el árbol, también de las subcarpetas).
            val uris = elegidos.flatMap { e ->
                if (!e.carpeta) listOf(Uri.fromFile(java.io.File(e.ruta)))
                else if (modo == ModoVista.ARBOL) todosMedios.filter { !it.imagen && it.ruta.startsWith(e.ruta + "/") }.map { it.uri }
                else lista.find { it.ruta == e.ruta }?.medios.orEmpty().filter { !it.imagen }.map { it.uri }
            }
            uris.forEach { Vistos.marcar(ctx, it, c == Cmd.VISTO) }
            sel.cambiar(emptySet()); refrescoVistos++
        } else { objetivo = elegidos; dialogo = c }
    }

    if (raizLista) {
        Rejilla(cuadricula) {
            if (historial.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { SeguirViendo(historial, marca) }
            if (lista.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("No hay videos, audios ni imágenes en el teléfono.", color = TextoSec, modifier = Modifier.padding(16.dp)) }
            val repetidos = lista.groupBy { it.nombre.lowercase() }.filterValues { it.size > 1 }.keys
            items(lista, key = { it.ruta }) { c ->
                // Dos "Camera" (DCIM y otra app): se dice de qué carpeta cuelga cada una.
                val padre = if (c.nombre.lowercase() in repetidos) c.ruta.substringBeforeLast('/').substringAfterLast('/') + " · " else ""
                val resumen = remember(c.ruta, marca, refrescoVistos) { resumenCarpeta(ctx, c.medios.filter { !it.imagen }.map { it.uri to it.modificado }) }
                val detalle = padre + contar(c.medios) + " · " + legible(c.tamano) + (resumen?.let { " · $it" } ?: "")
                FilaCarpeta(c.nombre, detalle, cuadricula, c.ruta in sel.marcados, onLongClick = { sel.alternar(c.ruta) }) { if (sel.activa) sel.alternar(c.ruta) else onCarpeta(c) }
            }
        }
    } else {
        val dirs = remember(medios) { medios.map { it.ruta.substringBeforeLast('/') }.distinct() }
        val nombresPorDir by produceState(emptyMap<String, List<String>>(), dirs, marca, campos.subtitulos) {
            value = if (!campos.subtitulos) emptyMap() else withContext(Dispatchers.IO) { dirs.associateWith { java.io.File(it).list()?.toList().orEmpty() } }
        }
        val uris = medios.map { it.uri }
        if (medios.isEmpty() && subs.isEmpty()) Text(if (modo == ModoVista.CARPETAS) "La carpeta quedó vacía." else "No hay archivos aquí.", color = TextoSec, modifier = Modifier.padding(16.dp))
        Rejilla(cuadricula) {
            items(subs, key = { it.ruta }) { c ->
                FilaCarpeta(
                    c.nombre, "${c.cantidad} archivo${if (c.cantidad == 1) "" else "s"} · ${legible(c.tamano)}", cuadricula, c.ruta in sel.marcados,
                    onLongClick = { sel.alternar(c.ruta) },
                ) { if (sel.activa) sel.alternar(c.ruta) else onArbol(c.ruta) }
            }
            items(medios, key = { it.ruta }) { m ->
                FilaArchivo(
                    m.nombre, m.tamano, m.uri, m.video, m.duracion, formatosSubtitulos(m.nombre, nombresPorDir[m.ruta.substringBeforeLast('/')].orEmpty()), cuadricula,
                    marca + refrescoVistos, campos, version = "${m.tamano}-${m.modificado}", modificado = m.modificado, ancho = m.ancho, alto = m.alto,
                    seleccionado = m.ruta in sel.marcados, onLongClick = { sel.alternar(m.ruta) },
                ) { if (sel.activa) sel.alternar(m.ruta) else abrir(ctx, m.uri, uris) }
            }
        }
    }

    val nombreObj = descripcion(objetivo.map { it.nombre })
    val raiz = remember { android.os.Environment.getExternalStorageDirectory() }
    when (dialogo) {
        Cmd.COPIAR -> DestinoRed(nombreObj, onElegir = { destino ->
            val obj = objetivo; dialogo = null; sel.cambiar(emptySet()); pedirNotificaciones()
            obj.forEach { Copia.copiar(ctx, Uri.fromFile(java.io.File(it.ruta)), destino, carpeta = it.carpeta) }
        }) { dialogo = null }
        Cmd.MOVER -> DialogoMover(
            nombre = nombreObj,
            inicio = runCatching { java.io.File(objetivo[0].ruta).parentFile!!.relativeTo(raiz).path.replace('\\', '/') }.getOrDefault(""),
            raiz = "Teléfono",
            listar = { r -> java.io.File(raiz, r).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name }.orEmpty().sortedWith(::compararNatural) },
            crear = { r -> if (!java.io.File(raiz, r).mkdirs()) error("No se pudo crear la carpeta") },
            onMover = { r ->
                val obj = objetivo; dialogo = null; sel.cambiar(emptySet())
                alcance.launch {
                    val errores = lote(obj, { it.nombre }) { i ->
                        val d = java.io.File(raiz, r)
                        if (i.carpeta) Mover.carpetaLocal(ctx, java.io.File(i.ruta), d) else Mover.local(ctx, java.io.File(i.ruta), d)
                    }
                    avisar(ctx, { aviso = it }, "Movidos", obj.size, errores)
                    recarga++
                }
            },
            onCerrar = { dialogo = null },
        )
        Cmd.ELIMINAR -> DialogoEliminar(nombreObj, objetivo.count { !it.carpeta }, objetivo.count { it.carpeta }, onConfirmar = {
            val obj = objetivo; dialogo = null; sel.cambiar(emptySet())
            alcance.launch {
                val errores = lote(obj, { it.nombre }) { i -> Eliminar.local(ctx, java.io.File(i.ruta), i.carpeta) }
                avisar(ctx, { aviso = it }, "Eliminados", obj.size, errores)
                recarga++
            }
        }) { dialogo = null }
        Cmd.RENOMBRAR -> objetivo.firstOrNull()?.let { i ->
            DialogoRenombrar(i.nombre, i.carpeta, onAceptar = { nuevo ->
                dialogo = null; sel.cambiar(emptySet())
                alcance.launch {
                    val errores = lote(listOf(i), { it.nombre }) { Mover.renombrarLocal(ctx, java.io.File(it.ruta), nuevo, it.carpeta) }
                    avisar(ctx, { aviso = it }, "Renombrado", 1, errores)
                    recarga++
                }
            }) { dialogo = null }
        }
        else -> {}
    }
    aviso?.let { DialogoAviso(it) { aviso = null } }
}

/** Compartir con otras apps (WhatsApp, correo…) mediante el FileProvider de la app. */
private fun compartir(ctx: Context, archivos: List<java.io.File>) {
    if (archivos.isEmpty()) return
    val uris = ArrayList(archivos.map { androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.archivos", it) })
    val tipo = archivos.map { android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension.lowercase()) ?: "*/*" }.distinct().singleOrNull() ?: "*/*"
    val envio = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    runCatching {
        ctx.startActivity(Intent.createChooser(envio.setType(tipo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Toast.makeText(ctx, "No se pudo compartir: ${it.message}", Toast.LENGTH_LONG).show() }
}

@Composable
private fun DialogoEliminar(nombre: String, archivos: Int, carpetas: Int, onConfirmar: () -> Unit, onCerrar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("¿Eliminar $nombre?") },
        text = {
            Text(
                listOfNotNull(
                    "Se eliminarán " + listOfNotNull(
                        archivos.takeIf { it > 0 }?.let { "$it archivo${if (it == 1) "" else "s"}" },
                        carpetas.takeIf { it > 0 }?.let { "$it carpeta${if (it == 1) "" else "s"}" },
                    ).joinToString(" y ") + ".",
                    "Esto no se puede deshacer.",
                    if (carpetas > 0) "Las carpetas se borran con todo lo que contienen." else null,
                    if (archivos > 0) "También se borran los subtítulos de cada video." else null,
                ).joinToString(" ")
            )
        },
        confirmButton = { TextButton(onClick = onConfirmar) { Text("Eliminar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}

/** Pide el nombre nuevo; en un archivo la extensión se conserva. */
@Composable
private fun DialogoRenombrar(nombre: String, carpeta: Boolean, onAceptar: (String) -> Unit, onCerrar: () -> Unit) {
    val ext = if (carpeta || !nombre.contains('.')) "" else "." + nombre.substringAfterLast('.')
    var t by remember { mutableStateOf(nombre.removeSuffix(ext)) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Renombrar") },
        text = { OutlinedTextField(t, { t = it }, singleLine = true, label = { Text("Nombre") }, suffix = { if (ext.isNotEmpty()) Text(ext) }) },
        confirmButton = { TextButton(enabled = nombreValido(t.trim()), onClick = { onAceptar(t.trim() + ext) }) { Text("Renombrar") } },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}

@Composable
private fun DialogoAviso(texto: String, onCerrar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCerrar,
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { Text(texto) } },
        confirmButton = { TextButton(onClick = onCerrar) { Text("Entendido") } },
    )
}

private fun contar(medios: List<Medio>): String {
    val v = medios.count { it.video }
    val i = medios.count { it.imagen }
    val a = medios.size - v - i
    return listOfNotNull(
        v.takeIf { it > 0 }?.let { "$it video${if (it == 1) "" else "s"}" },
        a.takeIf { it > 0 }?.let { "$it audio${if (it == 1) "" else "s"}" },
        i.takeIf { it > 0 }?.let { if (it == 1) "1 imagen" else "$it imágenes" },
    ).joinToString(" · ")
}

@Composable
private fun SeguirViendo(historial: List<Visto>, marca: Int) {
    val ctx = LocalContext.current
    Column(Modifier.padding(bottom = 8.dp)) {
        Text("Seguir viendo", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(historial, key = { it.uri.toString() }) { v ->
                Column(Modifier.width(168.dp).clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = { reproducir(ctx, v.uri) }, onLongClick = { Historial.quitar(ctx, v.uri) })) {
                    Portada(v.uri, esVideo(v.nombre), Modifier.fillMaxWidth().aspectRatio(16f / 9), 0, marca)
                    Text(v.nombre, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// ---------- Red ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Equipos(servidores: List<Servidor>, marca: Int, onAbrir: (Servidor) -> Unit, onCarpeta: (UbicacionRed) -> Unit, onEditar: (Servidor) -> Unit, onNuevo: () -> Unit) {
    val ctx = LocalContext.current
    var cambio by remember { mutableIntStateOf(0) }
    // Solo las de equipos que siguen guardados: sin sus credenciales no se pueden abrir.
    val favoritas = remember(servidores, marca, cambio) {
        Visitas.leer(ctx).mapNotNull { c ->
            val uri = Uri.parse(c)
            val share = uri.pathSegments.firstOrNull() ?: return@mapNotNull null
            servidores.find { it.host == uri.authority && (it.share.isEmpty() || it.share == share) }
                ?.let { c to UbicacionRed(it, share, uri.pathSegments.drop(1).joinToString("/")) }
        }.take(10)
    }
    LazyVerticalGrid(GridCells.Adaptive(112.dp), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(servidores) { s ->
            Equipo(Icons.Filled.Computer, Tarjeta, Naranja, s.share.ifEmpty { s.host }, if (s.share.isEmpty()) null else s.host,
                Modifier.combinedClickable(onClick = { onAbrir(s) }, onLongClick = { onEditar(s) }))
        }
        item { Equipo(Icons.Filled.Add, Naranja, Color.Black, "Agregar", null, Modifier.combinedClickable(onClick = onNuevo)) }
        if (servidores.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Agrega tu PC o NAS con su IP (por ejemplo 192.168.100.149) y tu usuario de Windows. Mantén pulsado un equipo para editarlo.", color = TextoSec)
        }
        if (favoritas.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Carpetas favoritas", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                for ((clave, u) in favoritas) FilaCarpeta(
                    u.ruta.substringAfterLast('/').ifEmpty { u.share }, u.titulo.substringBeforeLast('\\'), false,
                    onLongClick = { Visitas.quitar(ctx, clave); cambio++; Toast.makeText(ctx, "Quitada de favoritas", Toast.LENGTH_SHORT).show() },
                ) { onCarpeta(u) }
            }
        }
    }
}

@Composable
private fun Equipo(icono: ImageVector, fondo: Color, tinte: Color, nombre: String, detalle: String?, modifier: Modifier) {
    Column(modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(fondo), contentAlignment = Alignment.Center) {
            Icon(icono, null, Modifier.size(38.dp), tint = tinte)
        }
        Text(nombre, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        detalle?.let { Text(it, maxLines = 1, fontSize = 12.sp, color = TextoSec) }
    }
}

@Composable
private fun Navegador(u: UbicacionRed, vista: Vista, marca: Int, sel: Sel, onIr: (UbicacionRed?) -> Unit) {
    val ctx = LocalContext.current
    val orden = vista.orden
    val cuadricula = vista.cuadricula
    val campos = vista.campos
    var entradas by remember { mutableStateOf<List<Entrada>?>(null) }
    var nombres by remember { mutableStateOf(emptyList<String>()) } // todo el directorio, para ver qué subtítulos hay
    var error by remember { mutableStateOf<String?>(null) }
    var intento by remember { mutableIntStateOf(0) }
    var dialogo by remember { mutableStateOf<Cmd?>(null) }
    var objetivo by remember { mutableStateOf(emptyList<Entrada>()) }
    var refrescoVistos by remember { mutableIntStateOf(0) }
    var aviso by remember { mutableStateOf<String?>(null) }
    val pedirNotificaciones = rememberPedirNotificaciones()
    val alcance = rememberCoroutineScope() // con la pantalla, no con el diálogo: cerrarlo no debe cancelar el refresco

    LaunchedEffect(u, intento, vista.imagenes) {
        entradas = null; error = null
        try {
            val todas = withContext(Dispatchers.IO) {
                if (u.share.isEmpty()) Smb.compartidas(ctx, u.servidor.host).map { Entrada(it, true, 0) }
                else Smb.listar(ctx, u.servidor.host, u.share, u.ruta)
            }
            nombres = todas.filter { !it.carpeta }.map { it.nombre }
            val conImagenes = Ajustes.mostrarImagenes(ctx)
            entradas = todas.filter { it.carpeta || (esMedia(it.nombre) && (conImagenes || !esImagen(it.nombre))) }
        } catch (e: Exception) {
            android.util.Log.w("Reproductor", "No se pudo listar ${u.titulo}", e)
            error = generateSequence(e as Throwable) { it.cause }.last().let { it.message ?: it.javaClass.simpleName }
        }
    }

    val lista = entradas?.let { todas ->
        fun ord(l: List<Entrada>) = l.ordenadoPor(
            orden, { it.nombre }, { it.modificado }, { if (it.carpeta) 0 else it.tamano },
            { if (it.carpeta) 0 else Miniaturas.duracion(ctx, claveMiniatura(u.uri(it.nombre), "${it.tamano}-${it.modificado}")) },
            tiempo = { if (it.carpeta) 0 else Vistos.posicion(ctx, u.uri(it.nombre)) },
            estado = { if (it.carpeta || esImagen(it.nombre)) 1 else Vistos.estado(ctx, u.uri(it.nombre), 0, it.modificado).avance.ordinal },
            tipo = { if (it.carpeta) "" else it.nombre.substringAfterLast('.', "") }, ruta = { it.nombre },
        )
        if (vista.carpetasPrimero) todas.partition { it.carpeta }.let { (d, a) -> ord(d) + ord(a) } else ord(todas)
    }
    val uris = lista.orEmpty().filter { !it.carpeta }.map { u.uri(it.nombre) }
    val items = if (u.share.isEmpty()) emptyList() else lista.orEmpty()
    SideEffect { sel.total(items.size) }
    LaunchedEffect(sel.cmd) {
        val c = sel.cmd ?: return@LaunchedEffect
        sel.hecho()
        if (c == Cmd.TODO) { sel.cambiar(if (sel.marcados.size >= items.size) emptySet() else items.map { it.nombre }.toSet()); return@LaunchedEffect }
        val elegidos = items.filter { it.nombre in sel.marcados }
        if (elegidos.isNotEmpty() && (c == Cmd.VISTO || c == Cmd.NO_VISTO)) {
            elegidos.filter { !it.carpeta }.forEach { Vistos.marcar(ctx, u.uri(it.nombre), c == Cmd.VISTO) }
            sel.cambiar(emptySet()); refrescoVistos++
        } else if (elegidos.isNotEmpty() && c != Cmd.COMPARTIR) { objetivo = elegidos; dialogo = c }
    }
    when {
        error != null -> Column(Modifier.padding(16.dp)) {
            Text("No se pudo abrir: $error", color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { intento++ }) { Text("Reintentar") }
        }
        lista == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        lista.isEmpty() -> Text(
            if (u.share.isEmpty()) "El equipo no comparte ninguna carpeta." else "No hay carpetas ni archivos de audio, video o imagen.",
            color = TextoSec, modifier = Modifier.padding(16.dp),
        )
        else -> Rejilla(cuadricula) {
            items(lista, key = { it.nombre }) { e ->
                // Una carpeta compartida entera (la lista de arriba del todo) no se ofrece: puede ser todo un disco.
                if (e.carpeta) FilaCarpeta(
                    e.nombre, null, cuadricula, e.nombre in sel.marcados, onLongClick = if (u.share.isEmpty()) null else ({ sel.alternar(e.nombre) }),
                ) { if (sel.activa) sel.alternar(e.nombre) else onIr(u.entrar(e.nombre)) }
                else {
                    val uri = u.uri(e.nombre)
                    FilaArchivo(
                        e.nombre, e.tamano, uri, esVideo(e.nombre), 0, formatosSubtitulos(e.nombre, nombres), cuadricula, marca + refrescoVistos, campos,
                        version = "${e.tamano}-${e.modificado}", modificado = e.modificado, seleccionado = e.nombre in sel.marcados, onLongClick = { sel.alternar(e.nombre) },
                    ) { if (sel.activa) sel.alternar(e.nombre) else abrir(ctx, uri, uris) }
                }
            }
        }
    }

    val nombreObj = descripcion(objetivo.map { it.nombre })
    val host = u.servidor.host
    when (dialogo) {
        Cmd.COPIAR -> DestinoTelefono(nombreObj, onElegir = { destino ->
            val obj = objetivo; dialogo = null; sel.cambiar(emptySet()); pedirNotificaciones()
            obj.forEach { Copia.copiar(ctx, u.uri(it.nombre), destino, carpeta = it.carpeta) }
        }) { dialogo = null }
        Cmd.MOVER -> DialogoMover(
            nombre = nombreObj,
            inicio = u.ruta,
            raiz = u.share,
            listar = { r -> Smb.listar(ctx, host, u.share, r).filter { it.carpeta }.map { it.nombre }.sortedWith(::compararNatural) },
            crear = { r -> Smb.disco(ctx, host, u.share).mkdir(r.replace('/', '\\')) },
            onMover = { r ->
                val obj = objetivo; dialogo = null; sel.cambiar(emptySet())
                alcance.launch {
                    val errores = lote(obj, { it.nombre }) { e -> if (e.carpeta) Mover.carpetaRed(ctx, u.uri(e.nombre), r) else Mover.red(ctx, u.uri(e.nombre), r) }
                    avisar(ctx, { aviso = it }, "Movidos", obj.size, errores)
                    intento++
                }
            },
            onCerrar = { dialogo = null },
        )
        Cmd.ELIMINAR -> DialogoEliminar(nombreObj, objetivo.count { !it.carpeta }, objetivo.count { it.carpeta }, onConfirmar = {
            val obj = objetivo; dialogo = null; sel.cambiar(emptySet())
            alcance.launch {
                val errores = lote(obj, { it.nombre }) { e -> Eliminar.red(ctx, u.uri(e.nombre), e.carpeta) }
                avisar(ctx, { aviso = it }, "Eliminados", obj.size, errores)
                intento++
            }
        }) { dialogo = null }
        Cmd.RENOMBRAR -> objetivo.firstOrNull()?.let { e ->
            DialogoRenombrar(e.nombre, e.carpeta, onAceptar = { nuevo ->
                dialogo = null; sel.cambiar(emptySet())
                alcance.launch {
                    val errores = lote(listOf(e), { it.nombre }) { Mover.renombrarRed(ctx, u.uri(it.nombre), nuevo, it.carpeta) }
                    avisar(ctx, { aviso = it }, "Renombrado", 1, errores)
                    intento++
                }
            }) { dialogo = null }
        }
        else -> {}
    }
    aviso?.let { DialogoAviso(it) { aviso = null } }
}

// ---------- Piezas comunes ----------

/** Lista (1 columna) o cuadrícula (2 en vertical, más si hay espacio). */
@Composable
private fun Rejilla(cuadricula: Boolean, contenido: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = if (cuadricula) GridCells.Adaptive(160.dp) else GridCells.Fixed(1),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (cuadricula) 14.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = contenido,
    )
}

@Composable
private fun FilaCarpeta(nombre: String, detalle: String?, cuadricula: Boolean, seleccionado: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val toque = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    if (cuadricula) {
        Column(Modifier.clip(RoundedCornerShape(10.dp)).realce(seleccionado).then(toque)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10).clip(RoundedCornerShape(10.dp)).background(Tarjeta), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Folder, null, Modifier.size(56.dp), tint = Naranja)
                if (seleccionado) Marca(Modifier.align(Alignment.TopEnd))
            }
            Text(nombre, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            detalle?.let { Text(it, fontSize = 12.sp, color = TextoSec, maxLines = 1) }
        }
    } else {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).realce(seleccionado).then(toque).padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 64.dp, height = 52.dp).clip(RoundedCornerShape(8.dp)).background(Tarjeta), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Folder, null, Modifier.size(34.dp), tint = Naranja)
                if (seleccionado) Marca(Modifier.align(Alignment.TopEnd))
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(nombre, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                detalle?.let { Text(it, fontSize = 13.sp, color = TextoSec) }
            }
        }
    }
}

@Composable
private fun FilaArchivo(
    nombre: String, tamano: Long, uri: Uri, video: Boolean, duracion: Long, subs: List<String>, cuadricula: Boolean, marca: Int, campos: Campos,
    version: String = "", seleccionado: Boolean = false, modificado: Long = 0, ancho: Int = 0, alto: Int = 0, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val toque = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    // Las imágenes no se "ven" en el sentido de nuevo / a medias / visto.
    val imagen = esImagen(nombre)
    val dur = if (imagen) 0L else remember(uri, marca, duracion) { duracion.takeIf { it > 0 } ?: Miniaturas.duracion(ctx, claveMiniatura(uri, version)) }
    val estado = if (imagen) null else remember(uri, marca) { Vistos.estado(ctx, uri, dur, modificado) }
    val detalle = listOfNotNull(
        if (campos.tamano) legible(tamano) else null,
        if (campos.duracion && !campos.miniatura && dur > 0) tiempo(dur) else null,
        if (campos.fecha && modificado > 0) fechaCorta(modificado) else null,
        if (campos.resolucion && ancho > 0 && alto > 0) "$ancho×$alto" else null,
        if (campos.extension) nombre.substringAfterLast('.', "").uppercase().ifEmpty { null } else null,
        if (!campos.miniatura && campos.subtitulos && subs.isNotEmpty()) "Sub " + subs.joinToString("·") else null,
        if (campos.estado) estado?.let { Vistos.texto(it) } else null,
    ).joinToString(" · ")
    val colorNombre = if (campos.estado && estado?.avance == Avance.VISTO) TextoSec else Color.Unspecified
    if (!campos.miniatura) {
        // Sin miniatura: fila compacta con un ícono.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).realce(seleccionado).then(toque).padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(if (imagen) Icons.Filled.Image else if (video) Icons.Filled.Movie else Icons.Filled.MusicNote, null, Modifier.size(28.dp), tint = if (seleccionado) Naranja else TextoSec)
                if (seleccionado) Marca(Modifier.align(Alignment.TopEnd))
            }
            Column(Modifier.padding(start = 10.dp)) {
                Text(nombre, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, color = colorNombre)
                if (detalle.isNotEmpty()) Text(detalle, fontSize = 12.sp, color = TextoSec, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    val subsVisibles = if (campos.subtitulos) subs else emptyList()
    val estadoPortada = if (campos.estado) estado else null
    if (cuadricula) {
        Column(Modifier.clip(RoundedCornerShape(10.dp)).realce(seleccionado).then(toque)) {
            Portada(uri, video, Modifier.fillMaxWidth().aspectRatio(16f / 9), duracion, marca, subsVisibles, version, seleccionado, estadoPortada, campos.duracion)
            Text(nombre, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            if (detalle.isNotEmpty()) Text(detalle, fontSize = 12.sp, color = TextoSec, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).realce(seleccionado).then(toque).padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Portada(uri, video, Modifier.width(132.dp).aspectRatio(16f / 9), duracion, marca, subsVisibles, version, seleccionado, estadoPortada, campos.duracion)
            Column(Modifier.padding(start = 14.dp)) {
                Text(nombre, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, color = colorNombre)
                if (detalle.isNotEmpty()) Text(detalle, fontSize = 13.sp, color = TextoSec)
            }
        }
    }
}

/** Realce naranja de lo seleccionado. */
private fun Modifier.realce(seleccionado: Boolean) =
    if (seleccionado) background(Color(0x33F97316), RoundedCornerShape(10.dp)).border(2.dp, Naranja, RoundedCornerShape(10.dp)) else this

@Composable
private fun Marca(modifier: Modifier) = Box(modifier.padding(5.dp).size(22.dp).background(Naranja, CircleShape), contentAlignment = Alignment.Center) {
    Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = Color.Black)
}

/** Miniatura con la duración abajo a la derecha y una barrita de lo ya visto. */
@Composable
private fun Portada(
    uri: Uri, video: Boolean, modifier: Modifier, duracionConocida: Long, marca: Int, subs: List<String> = emptyList(), version: String = "",
    marcado: Boolean = false, estado: EstadoVisto? = null, verDuracion: Boolean = true,
) {
    val ctx = LocalContext.current
    val clave = claveMiniatura(uri, version)
    var imagen by remember(clave) { mutableStateOf(Miniaturas.enMemoria(clave)) }
    var duracion by remember(clave) { mutableLongStateOf(duracionConocida.takeIf { it > 0 } ?: Miniaturas.duracion(ctx, clave)) }
    LaunchedEffect(clave) {
        if (imagen == null) imagen = Miniaturas.obtener(ctx, uri, clave)
        if (duracion == 0L) duracion = Miniaturas.duracion(ctx, clave)
    }
    val progreso = estado?.fraccion ?: remember(clave, duracion, marca) { Historial.progreso(ctx, uri, duracion) }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Tarjeta)) {
        val img = imagen
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(if (esImagen(nombreDe(uri))) Icons.Filled.Image else if (video) Icons.Filled.Movie else Icons.Filled.MusicNote, null, Modifier.size(32.dp).align(Alignment.Center), tint = TextoSec)
        // Formatos de subtítulo junto al video: "SRT", "SRT·ASS".
        if (subs.isNotEmpty()) Text(
            subs.joinToString("·"), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black,
            modifier = Modifier.align(Alignment.TopStart).padding(5.dp).background(Naranja, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
        )
        if (verDuracion && duracion > 0) Text(
            tiempo(duracion), fontSize = 11.sp, color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color(0xB0000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
        )
        if (marcado) Marca(Modifier.align(Alignment.TopEnd))
        else estado?.let { MarcaVisto(it, Modifier.align(Alignment.TopEnd).padding(5.dp)) }
        progreso?.let {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF)))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(it).height(3.dp).background(Naranja))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableSimple(onClick: () -> Unit) = combinedClickable(onClick = onClick)

@Composable
private fun DialogoServidor(inicial: Servidor?, onGuardar: (Servidor) -> Unit, onBorrar: (() -> Unit)?, onCerrar: () -> Unit) {
    var host by remember { mutableStateOf(inicial?.host ?: "") }
    var share by remember { mutableStateOf(inicial?.share ?: "") }
    var usuario by remember { mutableStateOf(inicial?.usuario ?: "") }
    var clave by remember { mutableStateOf(inicial?.clave ?: "") }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (inicial == null) "Equipo de red" else "Editar equipo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(host, { host = it.trim() }, label = { Text("PC o IP (192.168.1.10)") }, singleLine = true)
                OutlinedTextField(usuario, { usuario = it }, label = { Text("Usuario (vacío = invitado)") }, singleLine = true)
                OutlinedTextField(
                    clave, { clave = it }, label = { Text("Contraseña") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                OutlinedTextField(share, { share = it.trim().trim('\\', '/') }, label = { Text("Carpeta compartida (opcional)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onGuardar(Servidor(host, share, usuario.trim(), clave)) }, enabled = host.isNotBlank()) { Text("Guardar") }
        },
        dismissButton = { onBorrar?.let { TextButton(onClick = it) { Text("Borrar") } } },
    )
}

/** Elegir la carpeta destino dentro del mismo lugar. Las rutas son relativas a la raíz, con "/". */
@Composable
private fun DialogoMover(
    nombre: String, inicio: String, raiz: String,
    listar: suspend (String) -> List<String>, crear: suspend (String) -> Unit,
    onMover: (String) -> Unit, onCerrar: () -> Unit,
    titulo: String = "Mover $nombre", boton: String = "Mover aquí", sePuedeElegir: (String) -> Boolean = { true },
) {
    var ruta by remember { mutableStateOf(inicio.trim('/')) }
    var recarga by remember { mutableIntStateOf(0) }
    var nueva by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val alcance = rememberCoroutineScope()
    val hijas by produceState<List<String>?>(null, ruta, recarga) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { listar(ruta) }.onFailure { error = it.message }.getOrDefault(emptyList()) }
    }
    fun hija(n: String) = if (ruta.isEmpty()) n else "$ruta/$n"
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(titulo, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 18.sp) },
        text = {
            Column {
                Text(listOf(raiz, ruta).filter { it.isNotEmpty() }.joinToString("/"), color = Naranja, fontSize = 13.sp, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 340.dp)) {
                    if (ruta.isNotEmpty()) FilaDestino(Icons.Filled.ArrowUpward, "Subir") { ruta = ruta.substringBeforeLast('/', "") }
                    val l = hijas
                    if (l == null) CircularProgressIndicator(Modifier.padding(12.dp))
                    else androidx.compose.foundation.lazy.LazyColumn {
                        items(l) { n -> FilaDestino(Icons.Filled.Folder, n) { ruta = hija(n) } }
                    }
                }
                FilaDestino(Icons.Filled.CreateNewFolder, "Nueva carpeta aquí") { nueva = "" }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(enabled = sePuedeElegir(ruta), onClick = { onMover(ruta) }) { Text(boton) } },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
    nueva?.let { n ->
        AlertDialog(
            onDismissRequest = { nueva = null },
            title = { Text("Nueva carpeta") },
            text = { OutlinedTextField(n, { nueva = it }, singleLine = true, label = { Text("Nombre") }) },
            confirmButton = {
                TextButton(enabled = n.isNotBlank() && n.none { it in "\\/:*?\"<>|" }, onClick = {
                    val r = hija(n.trim())
                    nueva = null
                    alcance.launch {
                        runCatching { withContext(Dispatchers.IO) { crear(r) } }
                            .onSuccess { ruta = r; error = null }.onFailure { error = "No se pudo crear: ${it.message}" }
                        recarga++
                    }
                }) { Text("Crear") }
            },
            dismissButton = { TextButton(onClick = { nueva = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun FilaDestino(icono: ImageVector, texto: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).combinedClickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icono, null, tint = Naranja)
        Text(texto, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** La miniatura y la duración guardadas valen mientras el archivo no cambie: la clave lleva tamaño y fecha. */
private fun claveMiniatura(uri: Uri, version: String) = if (version.isEmpty()) uri.toString() else "$uri#$version"

/** Elegir carpeta destino en la red: equipo / carpeta compartida / subcarpetas. */
@Composable
private fun DestinoRed(nombre: String, onElegir: (Uri) -> Unit, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    val hosts = remember { Servidores.leer(ctx).map { it.host }.distinct() }
    if (hosts.isEmpty()) {
        AlertDialog(onDismissRequest = onCerrar, text = { Text("Primero agrega tu PC en la pestaña Red.") },
            confirmButton = { TextButton(onClick = onCerrar) { Text("Entendido") } })
        return
    }
    fun partes(r: String) = r.split('/').filter { it.isNotEmpty() }
    DialogoMover(
        nombre = nombre, inicio = if (hosts.size == 1) hosts[0] else "", raiz = "Red",
        listar = { r ->
            val s = partes(r)
            when (s.size) {
                0 -> hosts
                1 -> Smb.compartidas(ctx, s[0])
                else -> Smb.listar(ctx, s[0], s[1], s.drop(2).joinToString("/")).filter { it.carpeta }.map { it.nombre }.sortedWith(::compararNatural)
            }
        },
        crear = { r ->
            val s = partes(r)
            if (s.size < 3) error("Elige primero una carpeta compartida")
            Smb.disco(ctx, s[0], s[1]).mkdir(s.drop(2).joinToString("\\"))
        },
        onMover = { r -> val s = partes(r); onElegir(Smb.uri(s[0], s[1], s.drop(2).joinToString("/"))) },
        onCerrar = onCerrar,
        titulo = "Copiar $nombre a la PC", boton = "Copiar aquí", sePuedeElegir = { partes(it).size >= 2 },
    )
}

/** Elegir carpeta destino en el teléfono. */
@Composable
private fun DestinoTelefono(nombre: String, onElegir: (Uri) -> Unit, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    if (!Local.tienePermiso(ctx)) {
        AlertDialog(onDismissRequest = onCerrar, text = { Text("Primero da acceso a los archivos en la pestaña Local.") },
            confirmButton = { TextButton(onClick = onCerrar) { Text("Entendido") } })
        return
    }
    val raiz = remember { android.os.Environment.getExternalStorageDirectory() }
    DialogoMover(
        nombre = nombre, inicio = "Download", raiz = "Teléfono",
        listar = { r -> java.io.File(raiz, r).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name }.orEmpty().sortedWith(::compararNatural) },
        crear = { r -> if (!java.io.File(raiz, r).mkdirs()) error("No se pudo crear la carpeta") },
        onMover = { r -> onElegir(Uri.fromFile(java.io.File(raiz, r))) },
        onCerrar = onCerrar,
        titulo = "Copiar $nombre al teléfono", boton = "Copiar aquí",
    )
}

/** Android 13+: pide permiso de notificaciones (para ver el avance de la copia). La copia sigue igual sin él. */
@Composable
private fun rememberPedirNotificaciones(): () -> Unit {
    val ctx = LocalContext.current
    val lanzador = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) lanzador.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
