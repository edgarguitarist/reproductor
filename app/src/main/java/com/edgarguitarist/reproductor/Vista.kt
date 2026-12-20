@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.edgarguitarist.reproductor

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Cómo se listan los archivos del teléfono. */
enum class ModoVista(val texto: String) { CARPETAS("Carpetas"), TODOS("Todos los archivos"), ARBOL("Carpetas › Subcarpetas") }

/** Qué datos se muestran en cada archivo. */
data class Campos(
    val miniatura: Boolean = true, val duracion: Boolean = true, val tamano: Boolean = true, val fecha: Boolean = false,
    val resolucion: Boolean = false, val extension: Boolean = false, val subtitulos: Boolean = true, val estado: Boolean = true,
)

data class Vista(
    val modo: ModoVista = ModoVista.CARPETAS, val cuadricula: Boolean = false, val orden: Orden = Orden(),
    val campos: Campos = Campos(), val carpetasPrimero: Boolean = true, val imagenes: Boolean = true,
)

object VistaPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("vista", Context.MODE_PRIVATE)

    fun leer(ctx: Context): Vista {
        val p = p(ctx)
        return Vista(
            modo = ModoVista.entries.getOrElse(p.getInt("modo", 0)) { ModoVista.CARPETAS },
            cuadricula = p.getBoolean("cuadricula", false),
            orden = Orden(Criterio.entries.getOrElse(p.getInt("orden", 0)) { Criterio.NOMBRE }, p.getBoolean("orden_desc", false)),
            campos = Campos(
                p.getBoolean("c_miniatura", true), p.getBoolean("c_duracion", true), p.getBoolean("c_tamano", true), p.getBoolean("c_fecha", false),
                p.getBoolean("c_resolucion", false), p.getBoolean("c_extension", false), p.getBoolean("c_subtitulos", true), p.getBoolean("c_estado", true),
            ),
            carpetasPrimero = p.getBoolean("carpetas_primero", true),
            imagenes = Ajustes.mostrarImagenes(ctx),
        )
    }

    fun guardar(ctx: Context, v: Vista) {
        val c = v.campos
        p(ctx).edit().putInt("modo", v.modo.ordinal).putBoolean("cuadricula", v.cuadricula)
            .putInt("orden", v.orden.criterio.ordinal).putBoolean("orden_desc", v.orden.descendente)
            .putBoolean("c_miniatura", c.miniatura).putBoolean("c_duracion", c.duracion).putBoolean("c_tamano", c.tamano).putBoolean("c_fecha", c.fecha)
            .putBoolean("c_resolucion", c.resolucion).putBoolean("c_extension", c.extension).putBoolean("c_subtitulos", c.subtitulos).putBoolean("c_estado", c.estado)
            .putBoolean("carpetas_primero", v.carpetasPrimero).apply()
        Ajustes.ponerMostrarImagenes(ctx, v.imagenes)
    }
}

data class Subcarpeta(val nombre: String, val ruta: String, val cantidad: Int, val tamano: Long, val modificado: Long, val duracion: Long)

/** Lo que hay en [dir] según las rutas de MediaStore: subcarpetas con medios (contando todos los niveles) y los archivos directos. */
fun hijosArbol(medios: List<Medio>, dir: String): Pair<List<Subcarpeta>, List<Medio>> {
    val pre = dir.trimEnd('/') + "/"
    val directos = ArrayList<Medio>()
    val subs = LinkedHashMap<String, MutableList<Medio>>()
    for (m in medios) {
        if (!m.ruta.startsWith(pre)) continue
        val resto = m.ruta.substring(pre.length)
        val i = resto.indexOf('/')
        if (i < 0) directos += m else subs.getOrPut(resto.substring(0, i)) { ArrayList() } += m
    }
    return subs.map { (n, l) -> Subcarpeta(n, pre + n, l.size, l.sumOf { it.tamano }, l.maxOf { it.modificado }, l.sumOf { it.duracion }) } to directos
}

fun List<Medio>.ordenarMedios(ctx: Context, o: Orden): List<Medio> = ordenadoPor(
    o, { it.nombre }, { it.modificado }, { it.tamano }, { it.duracion },
    tiempo = { Vistos.posicion(ctx, it.uri) },
    estado = { if (it.imagen) 1 else Vistos.estado(ctx, it.uri, it.duracion, it.modificado).avance.ordinal },
    tipo = { it.nombre.substringAfterLast('.', "") }, ruta = { it.ruta }, resolucion = { it.ancho.toLong() * it.alto },
)

fun fechaCorta(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))

private fun Criterio.icono(): ImageVector = when (this) {
    Criterio.NOMBRE -> Icons.Filled.Title
    Criterio.FECHA -> Icons.Filled.DateRange
    Criterio.TAMANO -> Icons.Filled.Storage
    Criterio.DURACION -> Icons.Filled.Timer
    Criterio.TIEMPO -> Icons.Filled.PlayCircle
    Criterio.ESTADO -> Icons.Filled.Visibility
    Criterio.TIPO -> Icons.Filled.Description
    Criterio.RUTA -> Icons.Filled.Folder
    Criterio.RESOLUCION -> Icons.Filled.AspectRatio
}

@Composable
private fun Opcion(texto: String, icono: ImageVector, activo: Boolean, onClick: () -> Unit) = FilterChip(
    selected = activo, onClick = onClick, label = { Text(texto) }, leadingIcon = { Icon(icono, null, Modifier.size(18.dp)) },
)

@Composable
private fun Seccion(titulo: String) =
    Text(titulo, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))

@Composable
private fun Interruptor(texto: String, valor: Boolean, onCambio: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
) { Text(texto); Switch(valor, onCambio) }

/** Panel "Vista": todo se edita en una copia y se aplica al pulsar Hecho. [local]: se ofrece el modo; [red]: "Carpetas primero". */
@Composable
fun PanelVista(inicial: Vista, local: Boolean, red: Boolean, onHecho: (Vista) -> Unit, onCancelar: () -> Unit) {
    var v by remember { mutableStateOf(inicial) }
    val c = v.campos
    ModalBottomSheet(onDismissRequest = onCancelar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (local) {
                    Seccion("Modo de visualización")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in ModoVista.entries) Opcion(
                            m.texto, when (m) { ModoVista.CARPETAS -> Icons.Filled.Folder; ModoVista.TODOS -> Icons.Filled.Apps; ModoVista.ARBOL -> Icons.Filled.AccountTree },
                            v.modo == m,
                        ) { v = v.copy(modo = m) }
                    }
                }
                Seccion("Trazado")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Opcion("Lista", Icons.AutoMirrored.Filled.ViewList, !v.cuadricula) { v = v.copy(cuadricula = false) }
                    Opcion("Cuadrícula", Icons.Filled.GridView, v.cuadricula) { v = v.copy(cuadricula = true) }
                }
                Seccion("Ordenar por")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in Criterio.entries) Opcion(k.texto, k.icono(), v.orden.criterio == k) { v = v.copy(orden = v.orden.copy(criterio = k)) }
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val k = v.orden.criterio
                    Opcion(k.asc, k.icono(), !v.orden.descendente) { v = v.copy(orden = v.orden.copy(descendente = false)) }
                    Opcion(k.desc, k.icono(), v.orden.descendente) { v = v.copy(orden = v.orden.copy(descendente = true)) }
                }
                if (v.orden.criterio == Criterio.RESOLUCION && !local) Text("En la red no hay resolución: se ordena por nombre.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Seccion("Campos visibles")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Opcion("Miniatura", Icons.Filled.Image, c.miniatura) { v = v.copy(campos = c.copy(miniatura = !c.miniatura)) }
                    Opcion("Duración", Icons.Filled.Timer, c.duracion) { v = v.copy(campos = c.copy(duracion = !c.duracion)) }
                    Opcion("Tamaño", Icons.Filled.Storage, c.tamano) { v = v.copy(campos = c.copy(tamano = !c.tamano)) }
                    Opcion("Fecha", Icons.Filled.DateRange, c.fecha) { v = v.copy(campos = c.copy(fecha = !c.fecha)) }
                    if (local) Opcion("Resolución", Icons.Filled.AspectRatio, c.resolucion) { v = v.copy(campos = c.copy(resolucion = !c.resolucion)) }
                    Opcion("Extensión", Icons.Filled.Description, c.extension) { v = v.copy(campos = c.copy(extension = !c.extension)) }
                    Opcion("Subtítulos", Icons.Filled.Subtitles, c.subtitulos) { v = v.copy(campos = c.copy(subtitulos = !c.subtitulos)) }
                    Opcion("Estado de visto", Icons.Filled.Visibility, c.estado) { v = v.copy(campos = c.copy(estado = !c.estado)) }
                }
                Seccion("Avanzado")
                Interruptor("Mostrar imágenes", v.imagenes) { v = v.copy(imagenes = it) }
                if (red) Interruptor("Carpetas primero", v.carpetasPrimero) { v = v.copy(carpetasPrimero = it) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancelar) { Text("Cancelar") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onHecho(v) }) { Text("Hecho") }
            }
        }
    }
}
