package com.edgarguitarist.reproductor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumSet
import kotlin.coroutines.coroutineContext

private const val TAG = "copia"
private const val TAG_NOMBRE = "n:"
private const val CANAL = "copias"

/** Nombre temporal mientras se copia; solo al terminar bien se renombra al final. */
internal fun nombreParte(nombre: String) = "$nombre.parte"

/** Ruta de [nombre] dentro de la carpeta [dir] ("" = raíz) con el separador [sep]. */
internal fun rutaEn(dir: String, nombre: String, sep: Char) = if (dir.isEmpty()) nombre else "$dir$sep$nombre"

/** Copia archivos entre el teléfono (file://) y la PC o NAS (smb://), en cualquier dirección, en segundo plano. */
object Copia {
    /** Encola la copia de [origen] dentro de la carpeta [destino], con sus subtítulos. Una copia a la vez, en orden. */
    fun copiar(ctx: Context, origen: Uri, destino: Uri) {
        val nombre = origen.lastPathSegment ?: "archivo"
        val req = OneTimeWorkRequestBuilder<CopiaWorker>()
            .setInputData(workDataOf("origen" to origen.toString(), "destino" to destino.toString()))
            .addTag(TAG).addTag(TAG_NOMBRE + nombre)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("copias", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }
}

private class Lector(val tam: Long, val leer: (ByteArray, Long, Int) -> Int, val cerrar: () -> Unit)

/** Mensaje de error legible para el usuario (los de smbj suelen ser crípticos). */
private class ErrorCopia(msg: String) : Exception(msg)

class CopiaWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private var ultimo = 0L
    private var nombreActual = ""

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val origen = Uri.parse(inputData.getString("origen")!!)
        val destino = Uri.parse(inputData.getString("destino")!!)
        nombreActual = origen.lastPathSegment ?: "archivo"
        runCatching { setForeground(info(nombreActual, 0, 0)) } // sin permiso de notificaciones o desde segundo plano: sigue igual
        try {
            val subs = runCatching { subtitulosJunto(applicationContext, origen).map { it.first } }.getOrDefault(emptyList())
            val todos = listOf(origen) + subs
            // Primero se comprueba que no exista ninguno, para no dejar el video sin sus subtítulos a medias.
            todos.firstOrNull { existe(destino, it.lastPathSegment ?: "") }?.takeIf { it == origen }?.let {
                throw ErrorCopia("Ya existe «${it.lastPathSegment}» en el destino")
            }
            for (u in todos) {
                nombreActual = u.lastPathSegment ?: "archivo"
                if (u != origen && existe(destino, nombreActual)) continue // subtítulo ya presente: se salta
                copiarUno(u, destino)
            }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            val msg = if (e is ErrorCopia) e.message!! else "Error al copiar «$nombreActual»: ${e.message ?: e.javaClass.simpleName}"
            Result.failure(workDataOf("error" to msg, "nombre" to nombreActual))
        }
    }

    private fun existe(destino: Uri, nombre: String): Boolean = when (destino.scheme) {
        "smb" -> { val (s, dir) = Smb.ubicar(applicationContext, destino); s.fileExists(rutaEn(dir, nombre, '\\')) }
        else -> File(destino.path!!, nombre).exists()
    }

    private fun abrirOrigen(u: Uri): Lector = when (u.scheme) {
        "smb" -> {
            val (share, ruta) = Smb.ubicar(applicationContext, u)
            val f = Smb.abrirArchivo(share, ruta)
            Lector(f.fileInformation.standardInformation.endOfFile, { b, pos, n -> f.read(b, pos, 0, n) }, { runCatching { f.close() } })
        }
        else -> {
            val f = java.io.RandomAccessFile(File(u.path!!), "r")
            Lector(f.length(), { b, pos, n -> f.seek(pos); f.read(b, 0, n) }, { runCatching { f.close() } })
        }
    }

    private suspend fun copiarUno(origen: Uri, destino: Uri) {
        val nombre = origen.lastPathSegment ?: "archivo"
        val ctx = applicationContext
        val lector = try { abrirOrigen(origen) } catch (e: Exception) {
            throw ErrorCopia("No se pudo abrir «$nombre»: ${e.message ?: e.javaClass.simpleName}")
        }
        try {
            val total = lector.tam
            if (destino.scheme == "smb") {
                val (share, dir) = Smb.ubicar(ctx, destino)
                val final = rutaEn(dir, nombre, '\\')
                val parte = rutaEn(dir, nombreParte(nombre), '\\')
                if (share.fileExists(final)) throw ErrorCopia("Ya existe «$nombre» en el destino")
                if (share.fileExists(parte)) share.rm(parte) // resto de una copia interrumpida
                val buf = ByteArray(minOf(1 shl 20, share.treeConnect.session.connection.negotiatedProtocol.maxWriteSize.toInt()))
                val leer = minOf(buf.size, share.treeConnect.session.connection.negotiatedProtocol.maxReadSize.toInt())
                val f = share.openFile(parte, EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_CREATE, null)
                var bien = false
                try {
                    var pos = 0L
                    while (pos < total) {
                        coroutineContext.ensureActive()
                        val n = lector.leer(buf, pos, minOf(leer.toLong(), total - pos).toInt())
                        if (n <= 0) throw ErrorCopia("«$nombre» terminó antes de lo esperado")
                        f.write(buf, pos, 0, n)
                        pos += n
                        progreso(nombre, pos, total)
                    }
                    if (pos != total) throw ErrorCopia("El tamaño copiado de «$nombre» no coincide con el original")
                    f.rename(final, false)
                    bien = true
                } finally {
                    runCatching { f.close() }
                    if (!bien) runCatching { share.rm(parte) }
                }
            } else {
                val dir = File(destino.path!!)
                if (!dir.isDirectory) throw ErrorCopia("La carpeta de destino no existe")
                val final = File(dir, nombre)
                val parte = File(dir, nombreParte(nombre))
                if (final.exists()) throw ErrorCopia("Ya existe «$nombre» en el destino")
                val buf = ByteArray(1 shl 20)
                var bien = false
                try {
                    java.io.FileOutputStream(parte).use { out ->
                        var pos = 0L
                        while (pos < total) {
                            coroutineContext.ensureActive()
                            val n = lector.leer(buf, pos, minOf(buf.size.toLong(), total - pos).toInt())
                            if (n <= 0) throw ErrorCopia("«$nombre» terminó antes de lo esperado")
                            out.write(buf, 0, n)
                            pos += n
                            progreso(nombre, pos, total)
                        }
                        out.fd.sync()
                    }
                    if (parte.length() != total) throw ErrorCopia("El tamaño copiado de «$nombre» no coincide con el original")
                    if (!parte.renameTo(final)) throw ErrorCopia("No se pudo guardar «$nombre» en el destino")
                    bien = true
                } finally {
                    if (!bien) parte.delete()
                }
                MediaScannerConnection.scanFile(ctx, arrayOf(final.path), null, null)
            }
        } finally {
            lector.cerrar()
        }
    }

    private suspend fun progreso(nombre: String, copiados: Long, total: Long) {
        val t = System.currentTimeMillis()
        if (t - ultimo < 500 && copiados < total) return
        ultimo = t
        setProgress(workDataOf("copiados" to copiados, "total" to total, "nombre" to nombre))
        runCatching { setForeground(info(nombre, copiados, total)) }
    }

    private fun info(nombre: String, copiados: Long, total: Long): ForegroundInfo {
        val ctx = applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CANAL) == null)
            nm.createNotificationChannel(NotificationChannel(CANAL, "Copias de archivos", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Copiando $nombre")
            .setContentText(if (total > 0) "${mb(copiados)} / ${mb(total)}" else "Preparando…")
            .setProgress(if (total > 0) 1000 else 0, if (total > 0) (copiados * 1000 / total).toInt() else 0, total <= 0)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", WorkManager.getInstance(ctx).createCancelPendingIntent(id))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(id.hashCode(), n)
    }
}

private fun mb(b: Long) = if (b >= 1L shl 30) "%.2f GB".format(b / 1073741824.0) else "%.1f MB".format(b / 1048576.0)

/** Copias en curso (con progreso y Cancelar) y las que fallaron (con el motivo y Descartar). Sin copias, no dibuja nada. */
@Composable
fun BarraCopias(modifier: Modifier = Modifier) {
    val wm = WorkManager.getInstance(LocalContext.current)
    val lista by wm.getWorkInfosByTagFlow(TAG).collectAsState(emptyList())
    val activas = lista.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
    val fallidas = lista.filter { it.state == WorkInfo.State.FAILED }
    if (activas.isEmpty() && fallidas.isEmpty()) return
    fun nombre(w: WorkInfo): String =
        w.tags.firstOrNull { it.startsWith(TAG_NOMBRE) }?.removePrefix(TAG_NOMBRE) ?: "archivo"
    val naranja = Color(0xFFF97316)
    Column(
        modifier.fillMaxWidth().background(Color(0xFF1B1B20), RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (w in activas) {
            val p: Data = w.progress
            val total = p.getLong("total", 0)
            val copiados = p.getLong("copiados", 0)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Copiando ${p.getString("nombre") ?: nombre(w)}", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (w.state != WorkInfo.State.RUNNING) "En cola" else if (total > 0) "${copiados * 100 / total} % · ${mb(copiados)} / ${mb(total)}" else "Preparando…",
                            color = Color(0xFFB0B0B8), fontSize = 11.sp,
                        )
                    }
                    TextButton({ wm.cancelWorkById(w.id) }) { Text("Cancelar", color = naranja) }
                }
                if (total > 0 && w.state == WorkInfo.State.RUNNING)
                    LinearProgressIndicator(progress = { copiados.toFloat() / total }, Modifier.fillMaxWidth(), color = naranja, trackColor = Color(0xFF34343C))
            }
        }
        for (w in fallidas) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(w.outputData.getString("error") ?: "No se pudo copiar «${nombre(w)}»", color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton({ wm.pruneWork() }) { Text("Descartar", color = naranja) }
            }
        }
    }
}
