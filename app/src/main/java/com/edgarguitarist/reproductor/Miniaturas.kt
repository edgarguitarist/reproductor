package com.edgarguitarist.reproductor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Miniaturas de videos locales y de red, con caché en memoria y en disco. Las de red se sacan con
 * MediaMetadataRetriever leyendo el archivo por SMB a pedazos: la primera vez tarda, después salen del disco.
 */
object Miniaturas {
    private val memoria = LruCache<String, ImageBitmap>(120)
    private val fallidas = HashSet<String>()
    private val limite = Semaphore(2) // más en paralelo satura el Wi-Fi y el decodificador
    private const val ANCHO = 384
    private const val ALTO = 216

    fun enMemoria(clave: String): ImageBitmap? = memoria.get(clave)

    /** Duración en ms que se aprendió al sacar la miniatura de un archivo de red (0 si no se sabe). */
    fun duracion(ctx: Context, clave: String): Long = prefs(ctx).getLong(clave, 0)

    suspend fun obtener(ctx: Context, uri: Uri, clave: String = uri.toString()): ImageBitmap? {
        memoria.get(clave)?.let { return it }
        if (clave in fallidas) return null
        return withContext(Dispatchers.IO) {
            limite.withPermit {
                val archivo = File(ctx.cacheDir, "miniaturas/${hash(clave)}.jpg")
                val bmp = if (archivo.exists()) BitmapFactory.decodeFile(archivo.path)
                else runCatching { generar(ctx, uri, clave) }.getOrNull()?.also { guardar(it, archivo) }
                if (bmp == null) { fallidas += clave; null } else bmp.asImageBitmap().also { memoria.put(clave, it) }
            }
        }
    }

    private fun generar(ctx: Context, uri: Uri, clave: String): Bitmap? = when (uri.scheme) {
        "file" -> {
            val f = File(uri.path!!)
            val video = esVideo(f.name)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching {
                if (esImagen(f.name)) ThumbnailUtils.createImageThumbnail(f, Size(ANCHO, ANCHO), null)
                else if (video) ThumbnailUtils.createVideoThumbnail(f, Size(ANCHO, ALTO), null)
                else ThumbnailUtils.createAudioThumbnail(f, Size(ANCHO, ALTO), null)
            }.getOrNull()
            else if (esImagen(f.name)) escalada(f.readBytes())
            else @Suppress("DEPRECATION") if (video) ThumbnailUtils.createVideoThumbnail(f.path, android.provider.MediaStore.Video.Thumbnails.MINI_KIND) else null
        }
        "smb" -> Smb.conReconexion { deRed(ctx, uri, clave) }
        else -> null
    }

    /** Decodifica una imagen reducida (sin cargar la foto entera en memoria). */
    private fun escalada(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= ANCHO && o.outHeight / (s * 2) >= ANCHO) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            ?: runCatching { // HEIC/AVIF: BitmapFactory no siempre puede; ImageDecoder sí
                android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { d, info, _ ->
                    val f = maxOf(1, minOf(info.size.width, info.size.height) / ANCHO)
                    d.setTargetSize(info.size.width / f, info.size.height / f)
                }
            }.getOrNull()
    }

    private fun deRed(ctx: Context, uri: Uri, clave: String): Bitmap? {
        val (share, ruta) = Smb.ubicar(ctx, uri)
        Smb.abrirArchivo(share, ruta).use { f ->
            val tam = f.fileInformation.standardInformation.endOfFile
            val max = share.treeConnect.session.connection.negotiatedProtocol.maxReadSize
            if (esImagen(ruta)) {
                if (tam > 60L shl 20) return null // una imagen de más de 60 MB no se baja entera solo para la miniatura
                val b = ByteArray(tam.toInt())
                var leido = 0
                while (leido < b.size) {
                    val n = f.read(b, leido.toLong(), leido, minOf(b.size - leido, max))
                    if (n <= 0) break
                    leido += n
                }
                return escalada(b)
            }
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(object : MediaDataSource() {
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                        if (position >= tam) return -1
                        return f.read(buffer, position, offset, minOf(size.toLong(), max.toLong(), tam - position).toInt())
                    }
                    override fun getSize() = tam
                    override fun close() {}
                })
                val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                if (dur > 0) prefs(ctx).edit().putLong(clave, dur).apply()
                r.embeddedPicture?.let { return BitmapFactory.decodeByteArray(it, 0, it.size) } // carátula de un audio
                // 10 % del video, como mucho al minuto 2: evita los créditos de entrada en negro.
                val t = minOf(dur * 100, 120_000_000L)
                return r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, ANCHO, ALTO)
            } finally {
                r.release()
            }
        }
    }

    private fun guardar(b: Bitmap, f: File) {
        f.parentFile?.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("duraciones", Context.MODE_PRIVATE)
}

private val EXT_VIDEO = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "m2ts", "wmv", "flv", "3gp", "mpg", "mpeg")
fun esVideo(nombre: String) = nombre.substringAfterLast('.', "").lowercase() in EXT_VIDEO
