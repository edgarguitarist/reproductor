package com.edgarguitarist.reproductor

import android.content.Context
import android.net.Uri
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Entrada de un directorio remoto. */
data class Entrada(val nombre: String, val carpeta: Boolean, val tamano: Long)

val EXTENSIONES_MEDIA = setOf(
    "mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "m2ts", "wmv", "flv", "3gp", "mpg", "mpeg",
    "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma",
)

fun esMedia(nombre: String) = nombre.substringAfterLast('.', "").lowercase() in EXTENSIONES_MEDIA

/**
 * Acceso SMB2/3 con smbj. Las URIs son `smb://host/share/ruta/al/archivo`; las credenciales no viajan en la URI,
 * se buscan en [Servidores] por host y share.
 */
object Smb {
    // Android trae un BouncyCastle recortado sin MD4, que NTLM necesita: se usa el bcprov que trae smbj.
    private val cliente = SMBClient(
        SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(20, TimeUnit.SECONDS)
            .withSoTimeout(60, TimeUnit.SECONDS)
            .build()
    )
    private val discos = HashMap<String, DiskShare>()

    fun uri(host: String, share: String, ruta: String): Uri = Uri.Builder().scheme("smb").authority(host)
        .appendPath(share).apply { ruta.split('/').filter { it.isNotEmpty() }.forEach { appendPath(it) } }.build()

    /** (share conectado, ruta dentro del share con `\`). */
    fun ubicar(ctx: Context, uri: Uri): Pair<DiskShare, String> {
        val seg = uri.pathSegments
        return disco(ctx, uri.authority!!, seg[0]) to seg.drop(1).joinToString("\\")
    }

    @Synchronized
    fun disco(ctx: Context, host: String, share: String): DiskShare {
        val clave = "$host/$share".lowercase()
        discos[clave]?.takeIf { it.isConnected }?.let { return it }
        val s = Servidores.leer(ctx).firstOrNull { it.host.equals(host, true) && it.share.equals(share, true) }
        val auth = if (s == null || s.usuario.isBlank()) AuthenticationContext.guest()
        else {
            // "DOMINIO\usuario" o "usuario"
            val (dominio, usuario) = s.usuario.split('\\', limit = 2).let { if (it.size == 2) it[0] to it[1] else null to it[0] }
            AuthenticationContext(usuario, s.clave.toCharArray(), dominio)
        }
        // "host" o "host:puerto" (un NAS o Samba que no escucha en el 445)
        val puerto = host.substringAfter(':', "").toIntOrNull() ?: 445
        val sesion = cliente.connect(host.substringBefore(':'), puerto).authenticate(auth)
        return (sesion.connectShare(share) as DiskShare).also { discos[clave] = it }
    }

    fun listar(ctx: Context, host: String, share: String, ruta: String): List<Entrada> =
        disco(ctx, host, share).list(ruta.replace('/', '\\'))
            .filter { it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") }
            .map {
                Entrada(it.fileName, it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L, it.endOfFile)
            }
            .sortedWith(compareBy({ !it.carpeta }, { it.nombre.lowercase() }))

    fun abrirArchivo(share: DiskShare, ruta: String): File = share.openFile(
        ruta, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null
    )

    /** Los .srt que acompañan a un video en su carpeta del servidor, como URIs smb. */
    fun subtitulos(ctx: Context, video: Uri): List<Pair<Uri, SubtituloHermano>> {
        val seg = video.pathSegments
        val dir = seg.drop(1).dropLast(1).joinToString("/")
        val nombres = listar(ctx, video.authority!!, seg[0], dir).filter { !it.carpeta }.map { it.nombre }
        return subtitulosDe(seg.last(), nombres).map { uri(video.authority!!, seg[0], "$dir/${it.archivo}") to it }
    }
}
