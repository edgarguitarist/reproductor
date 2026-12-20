package com.edgarguitarist.reproductor

import android.content.Context
import android.net.Uri
import java.io.File

/** Un nombre que Windows y Android aceptan para un archivo o carpeta. */
fun nombreValido(n: String) = n.isNotBlank() && n.none { it in "\\/:*?\"<>|" }

/**
 * Qué archivos cambian de nombre al renombrar [viejo] a [nuevo] (ambos con extensión): el video y sus subtítulos
 * hermanos, que conservan su sufijo (`peli.es.srt` → `nuevo.es.srt`). El primer par es siempre el archivo principal.
 */
fun renombrarConSubtitulos(viejo: String, nuevo: String, archivos: List<String>): List<Pair<String, String>> {
    val base = viejo.substringBeforeLast('.')
    val nuevaBase = nuevo.substringBeforeLast('.')
    return listOf(viejo to nuevo) + subtitulosDe(viejo, archivos).map { it.archivo to nuevaBase + it.archivo.substring(base.length) }
}

/** Borra archivos (con sus subtítulos) y carpetas. Cada función devuelve null si salió bien o el mensaje de error. */
object Eliminar {
    suspend fun local(ctx: Context, f: File, carpeta: Boolean): String? {
        val rutas = ArrayList<String>()
        var ok = true
        if (carpeta) {
            f.walkTopDown().filter { it.isFile }.forEach { rutas += it.path }
            ok = f.deleteRecursively()
        } else {
            val dir = f.parentFile
            val subs = subtitulosDe(f.name, dir?.list()?.toList().orEmpty()).map { File(dir, it.archivo) }
            for (x in listOf(f) + subs) { rutas += x.path; if (!x.delete()) ok = false }
        }
        Mover.escanear(ctx, rutas.filter { !File(it).exists() }) // MediaStore olvida lo borrado
        if (!f.exists()) Mover.limpiarRastro(ctx, Uri.fromFile(f), carpeta)
        return if (ok) null else "No se pudo eliminar «${f.name}» por completo."
    }

    fun red(ctx: Context, uri: Uri, carpeta: Boolean): String? = try {
        Smb.conReconexion {
            val (share, ruta) = Smb.ubicar(ctx, uri)
            if (carpeta) share.rmdir(ruta, true)
            else {
                val dir = ruta.substringBeforeLast('\\', "")
                val nombre = ruta.substringAfterLast('\\')
                for (n in listOf(nombre) + subtitulosDe(nombre, share.list(dir).map { it.fileName }).map { it.archivo })
                    share.rm(if (dir.isEmpty()) n else "$dir\\$n")
            }
        }
        Mover.limpiarRastro(ctx, uri, carpeta)
        null
    } catch (e: Exception) {
        "No se pudo eliminar «${Uri.decode(uri.lastPathSegment.orEmpty())}»: ${e.message ?: e.javaClass.simpleName}"
    }
}
