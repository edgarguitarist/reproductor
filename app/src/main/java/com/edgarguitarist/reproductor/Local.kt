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
data class Medio(val ruta: String, val nombre: String, val tamano: Long, val duracion: Long, val video: Boolean) {
    val uri: Uri get() = Uri.fromFile(File(ruta))
}

/** Una carpeta del teléfono que tiene audio o video. */
data class CarpetaLocal(val ruta: String, val nombre: String, val medios: List<Medio>) {
    val tamano get() = medios.sumOf { it.tamano }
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
        )
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO})"
        val medios = ArrayList<Medio>()
        ctx.contentResolver.query(MediaStore.Files.getContentUri("external"), col, sel, null, null)?.use { c ->
            while (c.moveToNext()) {
                val ruta = c.getString(0) ?: continue
                medios += Medio(
                    ruta, c.getString(1) ?: ruta.substringAfterLast('/'), c.getLong(2), c.getLong(4),
                    c.getInt(3) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                )
            }
        }
        return agrupar(medios)
    }
}

/** Agrupa por carpeta; las que tienen video van primero, luego por nombre. */
fun agrupar(medios: List<Medio>): List<CarpetaLocal> =
    medios.groupBy { it.ruta.substringBeforeLast('/') }
        .map { (ruta, lista) -> CarpetaLocal(ruta, ruta.substringAfterLast('/'), lista.sortedBy { it.nombre.lowercase() }) }
        .sortedWith(compareBy({ it.medios.none(Medio::video) }, { it.nombre.lowercase() }))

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
