package com.edgarguitarist.reproductor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import java.io.File

/** Un archivo de audio o video del teléfono, tal como lo indexa MediaStore. */
data class Medio(val ruta: String, val nombre: String, val tamano: Long, val duracion: Long, val video: Boolean, val modificado: Long, val ancho: Int = 0, val alto: Int = 0) {
    val imagen get() = esImagen(nombre)
    val uri: Uri get() = Uri.fromFile(File(ruta))
}

/** Una carpeta del teléfono que tiene audio o video. */
data class CarpetaLocal(val ruta: String, val nombre: String, val medios: List<Medio>) {
    val tamano get() = medios.sumOf { it.tamano }
    val duracion get() = medios.sumOf { it.duracion }
    val modificado get() = medios.maxOf { it.modificado }
}

object Local {
    /**
     * Acceso a todos los archivos: hace falta para leer los .srt que acompañan a los videos (no son "medios" para
     * Android, así que READ_MEDIA_VIDEO no los deja ver). Es lo mismo que pide MX Player.
     */
    fun tienePermiso(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun intentPermiso(ctx: Context): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        else null // en Android 9-10 se pide READ_EXTERNAL_STORAGE con el diálogo normal

    fun carpetas(ctx: Context): List<CarpetaLocal> {
        val col = arrayOf(
            MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.MEDIA_TYPE, "duration",
            MediaStore.Files.FileColumns.DATE_MODIFIED, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT,
        )
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}, " +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE})"
        val medios = ArrayList<Medio>()
        ctx.contentResolver.query(MediaStore.Files.getContentUri("external"), col, sel, null, null)?.use { c ->
            while (c.moveToNext()) {
                val ruta = c.getString(0) ?: continue
                medios += Medio(
                    ruta, c.getString(1) ?: ruta.substringAfterLast('/'), c.getLong(2), c.getLong(4),
                    c.getInt(3) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO, c.getLong(5) * 1000, c.getInt(6), c.getInt(7),
                )
            }
        }
        return agrupar(medios)
    }
}

/** Agrupa por carpeta (el orden lo pone la pantalla). */
fun agrupar(medios: List<Medio>): List<CarpetaLocal> =
    medios.groupBy { it.ruta.substringBeforeLast('/') }.map { (ruta, lista) -> CarpetaLocal(ruta, ruta.substringAfterLast('/'), lista) }

/** Los subtítulos junto a un video, sea de red (smb) o del teléfono (file). Otras URIs no tienen carpeta que mirar. */
fun subtitulosJunto(ctx: Context, uri: Uri): List<Pair<Uri, SubtituloHermano>> = when (uri.scheme) {
    "smb" -> Smb.subtitulos(ctx, uri)
    "file" -> {
        val f = File(uri.path!!)
        val dir = f.parentFile
        subtitulosDe(f.name, dir?.list()?.toList().orEmpty()).map { Uri.fromFile(File(dir, it.archivo)) to it }
    }
    else -> emptyList()
}

/** Subtítulos de toda una lista de reproducción, listando cada carpeta una sola vez (por SMB cada listado cuesta). */
fun subtitulosDeLista(ctx: Context, uris: List<Uri>): List<List<Pair<Uri, SubtituloHermano>>> {
    val carpetas = HashMap<String, List<String>>()
    return uris.map { uri ->
        runCatching {
            when (uri.scheme) {
                "smb" -> {
                    val seg = uri.pathSegments
                    val dir = seg.drop(1).dropLast(1).joinToString("/")
                    val nombres = carpetas.getOrPut("${uri.authority}/${seg[0]}/$dir") {
                        Smb.listar(ctx, uri.authority!!, seg[0], dir).filter { !it.carpeta }.map { it.nombre }
                    }
                    subtitulosDe(seg.last(), nombres).map { Smb.uri(uri.authority!!, seg[0], "$dir/${it.archivo}") to it }
                }
                "file" -> {
                    val f = File(uri.path!!)
                    val dir = f.parentFile
                    val nombres = carpetas.getOrPut(dir?.path.orEmpty()) { dir?.list()?.toList().orEmpty() }
                    subtitulosDe(f.name, nombres).map { Uri.fromFile(File(dir, it.archivo)) to it }
                }
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }
}
