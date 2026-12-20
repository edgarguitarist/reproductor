package com.edgarguitarist.reproductor

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.util.EnumSet

/**
 * Mueve un archivo a otra carpeta del mismo lugar (teléfono, o la misma carpeta compartida de red), llevándose
 * sus subtítulos. Es un cambio de nombre: instantáneo aunque pese gigas. Nunca sobrescribe.
 * Devuelve null si salió bien, o el mensaje de error.
 */
object Mover {
    suspend fun local(ctx: Context, origen: File, destino: File): String? {
        val dir = origen.parentFile ?: return "No se encontró la carpeta del archivo."
        if (dir.canonicalPath == destino.canonicalPath) return "Ya está en esa carpeta."
        val todos = listOf(origen) + subtitulosDe(origen.name, dir.list()?.toList().orEmpty()).map { File(dir, it.archivo) }
        todos.firstOrNull { File(destino, it.name).exists() }?.let { return "En el destino ya hay un archivo «${it.name}»; no se movió nada." }
        val movidos = ArrayList<String>()
        for (f in todos) {
            val d = File(destino, f.name)
            if (!f.renameTo(d)) {
                return if (movidos.isEmpty()) "No se pudo mover (¿está en otra tarjeta de memoria?)."
                else "Se movió el video pero no «${f.name}»."
            }
            movidos += f.path
            movidos += d.path
        }
        migrar(ctx, Uri.fromFile(origen), Uri.fromFile(File(destino, origen.name)))
        escanear(ctx, movidos) // MediaStore se entera de que el archivo cambió de carpeta
        return null
    }

    /** [destino]: ruta dentro del mismo share, con "/" ("" = raíz del share). */
    fun red(ctx: Context, uri: Uri, destino: String): String? = Smb.conReconexion { redUnaVez(ctx, uri, destino) }

    private fun redUnaVez(ctx: Context, uri: Uri, destino: String): String? {
        val (share, ruta) = Smb.ubicar(ctx, uri)
        val dir = ruta.substringBeforeLast('\\', "")
        val dest = destino.trim('/').replace('/', '\\')
        if (dir.equals(dest, true)) return "Ya está en esa carpeta."
        val nombre = ruta.substringAfterLast('\\')
        val hermanos = subtitulosDe(nombre, share.list(dir).map { it.fileName }).map { it.archivo }
        val todos = listOf(nombre) + hermanos
        fun en(d: String, n: String) = if (d.isEmpty()) n else "$d\\$n"
        todos.firstOrNull { share.fileExists(en(dest, it)) }?.let { return "En el destino ya hay un archivo «$it»; no se movió nada." }
        for ((i, n) in todos.withIndex()) {
            try {
                share.openFile(en(dir, n), EnumSet.of(AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
                    .use { it.rename(en(dest, n), false) }
            } catch (e: Exception) {
                val causa = e.message ?: e.javaClass.simpleName
                return if (i == 0) "No se pudo mover: $causa" else "Se movió el video pero no «$n»: $causa"
            }
        }
        val seg = uri.pathSegments
        migrar(ctx, uri, Smb.uri(uri.authority!!, seg[0], if (dest.isEmpty()) nombre else "${destino.trim('/')}/$nombre"))
        return null
    }

    /** Que la posición guardada, el historial y la duración conocida sigan al archivo. */
    private fun migrar(ctx: Context, viejo: Uri, nuevo: Uri) {
        for (nombre in listOf("posiciones", "duraciones")) {
            val p = ctx.getSharedPreferences(nombre, Context.MODE_PRIVATE)
            val v = p.getLong(viejo.toString(), 0)
            if (v > 0) p.edit().remove(viejo.toString()).putLong(nuevo.toString(), v).apply()
        }
        Historial.renombrar(ctx, viejo, nuevo)
    }

    private suspend fun escanear(ctx: Context, rutas: List<String>) {
        val listo = CompletableDeferred<Unit>()
        val faltan = java.util.concurrent.atomic.AtomicInteger(rutas.size)
        MediaScannerConnection.scanFile(ctx, rutas.toTypedArray(), null) { _, _ -> if (faltan.decrementAndGet() == 0) listo.complete(Unit) }
        kotlinx.coroutines.withTimeoutOrNull(5000) { listo.await() }
    }
}
