package com.edgarguitarist.reproductor

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.DiskShare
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

    /** Que la posición guardada, el historial y la duración conocida sigan al archivo (o a todo lo que hay dentro de una carpeta). */
    internal fun migrar(ctx: Context, viejo: Uri, nuevo: Uri, carpeta: Boolean = false) {
        val v = viejo.toString()
        val n = nuevo.toString()
        for (nombre in listOf("posiciones", "duraciones", "visitas")) {
            val p = ctx.getSharedPreferences(nombre, Context.MODE_PRIVATE)
            val ed = p.edit()
            for ((k, valor) in p.all) if (esDe(k, v, carpeta) && valor is Long) ed.remove(k).putLong(n + k.substring(v.length), valor)
            ed.apply()
        }
        val vistos = ctx.getSharedPreferences("vistos", Context.MODE_PRIVATE)
        val edv = vistos.edit()
        for ((k, valor) in vistos.all) for (pre in listOf("d:", "v:"))
            if (k.startsWith(pre) && esDe(k.substring(2), v, carpeta) && valor is Long) edv.remove(k).putLong(pre + n + k.substring(2 + v.length), valor)
        edv.apply()
        for (h in Historial.leer(ctx)) if (esDe(h.uri.toString(), v, carpeta)) Historial.renombrar(ctx, h.uri, Uri.parse(n + h.uri.toString().substring(v.length)))
    }

    /** Borra posición, duración e historial de lo eliminado. */
    internal fun limpiarRastro(ctx: Context, uri: Uri, carpeta: Boolean) {
        val v = uri.toString()
        for (nombre in listOf("posiciones", "duraciones", "visitas")) {
            val p = ctx.getSharedPreferences(nombre, Context.MODE_PRIVATE)
            val ed = p.edit()
            for (k in p.all.keys) if (esDe(k, v, carpeta)) ed.remove(k)
            ed.apply()
        }
        val vistos = ctx.getSharedPreferences("vistos", Context.MODE_PRIVATE)
        val edv = vistos.edit()
        for (k in vistos.all.keys) if ((k.startsWith("d:") || k.startsWith("v:")) && esDe(k.substring(2), v, carpeta)) edv.remove(k)
        edv.apply()
        for (h in Historial.leer(ctx)) if (esDe(h.uri.toString(), v, carpeta)) Historial.quitar(ctx, h.uri)
    }

    private fun esDe(clave: String, base: String, carpeta: Boolean) = clave == base || (carpeta && clave.startsWith("$base/"))

    private fun en(d: String, n: String) = if (d.isEmpty()) n else "$d\\$n"

    /** Mueve una carpeta entera a [destino] (carpeta que la va a contener). Nunca sobrescribe. */
    suspend fun carpetaLocal(ctx: Context, origen: File, destino: File): String? {
        if (origen.parentFile?.canonicalPath == destino.canonicalPath) return "Ya está en esa carpeta."
        val o = origen.canonicalPath
        if (destino.canonicalPath == o || destino.canonicalPath.startsWith(o + File.separator)) return "No se puede mover una carpeta dentro de sí misma."
        return cambiarCarpetaLocal(ctx, origen, File(destino, origen.name))
    }

    private suspend fun cambiarCarpetaLocal(ctx: Context, origen: File, nuevo: File): String? {
        if (nuevo.exists()) return "Ya existe «${nuevo.name}» en el destino; no se movió nada."
        val viejas = origen.walkTopDown().filter { it.isFile }.map { it.path }.toList()
        if (!origen.renameTo(nuevo)) return "No se pudo mover «${origen.name}» (¿está en otra tarjeta de memoria?)."
        migrar(ctx, Uri.fromFile(origen), Uri.fromFile(nuevo), true)
        escanear(ctx, viejas + viejas.map { nuevo.path + it.substring(origen.path.length) })
        return null
    }

    /** Cambia el nombre de un archivo (con sus subtítulos) o de una carpeta. [nuevo]: nombre completo, con extensión. */
    suspend fun renombrarLocal(ctx: Context, origen: File, nuevo: String, carpeta: Boolean): String? {
        val dir = origen.parentFile ?: return "No se encontró la carpeta."
        if (nuevo == origen.name) return "Ese ya es el nombre."
        if (carpeta) return cambiarCarpetaLocal(ctx, origen, File(dir, nuevo))
        val pares = renombrarConSubtitulos(origen.name, nuevo, dir.list()?.toList().orEmpty())
        pares.firstOrNull { !it.first.equals(it.second, true) && File(dir, it.second).exists() }
            ?.let { return "Ya existe «${it.second}»; no se renombró nada." }
        val rutas = ArrayList<String>()
        for ((i, p) in pares.withIndex()) {
            if (!File(dir, p.first).renameTo(File(dir, p.second))) return if (i == 0) "No se pudo renombrar." else "Se renombró el archivo pero no «${p.first}»."
            rutas += File(dir, p.first).path
            rutas += File(dir, p.second).path
        }
        migrar(ctx, Uri.fromFile(origen), Uri.fromFile(File(dir, nuevo)))
        escanear(ctx, rutas)
        return null
    }

    /** Mueve una carpeta de red a [destino] (ruta dentro del mismo share, con "/"). */
    fun carpetaRed(ctx: Context, uri: Uri, destino: String): String? = Smb.conReconexion { carpetaRedUnaVez(ctx, uri, destino) }

    private fun carpetaRedUnaVez(ctx: Context, uri: Uri, destino: String): String? {
        val (share, ruta) = Smb.ubicar(ctx, uri)
        val dir = ruta.substringBeforeLast('\\', "")
        val dest = destino.trim('/').replace('/', '\\')
        val nombre = ruta.substringAfterLast('\\')
        if (dir.equals(dest, true)) return "Ya está en esa carpeta."
        if (dest.equals(ruta, true) || dest.startsWith("$ruta\\", true)) return "No se puede mover una carpeta dentro de sí misma."
        if (existe(share, en(dest, nombre))) return "En el destino ya hay «$nombre»; no se movió nada."
        try { renombrarEnShare(share, ruta, en(dest, nombre), true) } catch (e: Exception) { return "No se pudo mover «$nombre»: ${e.message ?: e.javaClass.simpleName}" }
        val seg = uri.pathSegments
        migrar(ctx, uri, Smb.uri(uri.authority!!, seg[0], en(destino.trim('/'), nombre).replace('\\', '/')), true)
        return null
    }

    fun renombrarRed(ctx: Context, uri: Uri, nuevo: String, carpeta: Boolean): String? = Smb.conReconexion {
        val (share, ruta) = Smb.ubicar(ctx, uri)
        val dir = ruta.substringBeforeLast('\\', "")
        val nombre = ruta.substringAfterLast('\\')
        if (nuevo == nombre) return@conReconexion "Ese ya es el nombre."
        val pares = if (carpeta) listOf(nombre to nuevo) else renombrarConSubtitulos(nombre, nuevo, share.list(dir).map { it.fileName })
        pares.firstOrNull { !it.first.equals(it.second, true) && existe(share, en(dir, it.second)) }
            ?.let { return@conReconexion "Ya existe «${it.second}»; no se renombró nada." }
        for ((i, p) in pares.withIndex()) {
            try { renombrarEnShare(share, en(dir, p.first), en(dir, p.second), carpeta && i == 0) } catch (e: Exception) {
                val causa = e.message ?: e.javaClass.simpleName
                return@conReconexion if (i == 0) "No se pudo renombrar: $causa" else "Se renombró el archivo pero no «${p.first}»: $causa"
            }
        }
        val seg = uri.pathSegments
        migrar(ctx, uri, Smb.uri(uri.authority!!, seg[0], (seg.drop(1).dropLast(1) + nuevo).joinToString("/")), carpeta)
        null
    }

    private fun existe(share: DiskShare, ruta: String) = share.fileExists(ruta) || share.folderExists(ruta)

    private fun renombrarEnShare(share: DiskShare, de: String, a: String, carpeta: Boolean) {
        val acceso = EnumSet.of(AccessMask.DELETE)
        if (carpeta) share.openDirectory(de, acceso, null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { it.rename(a, false) }
        else share.openFile(de, acceso, null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { it.rename(a, false) }
    }

    internal suspend fun escanear(ctx: Context, rutas: List<String>) {
        if (rutas.isEmpty()) return
        val listo = CompletableDeferred<Unit>()
        val faltan = java.util.concurrent.atomic.AtomicInteger(rutas.size)
        MediaScannerConnection.scanFile(ctx, rutas.toTypedArray(), null) { _, _ -> if (faltan.decrementAndGet() == 0) listo.complete(Unit) }
        kotlinx.coroutines.withTimeoutOrNull(5000) { listo.await() }
    }
}
