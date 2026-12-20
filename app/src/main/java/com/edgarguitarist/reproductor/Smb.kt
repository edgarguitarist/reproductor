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
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.File
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Entrada de un directorio remoto. */
data class Entrada(val nombre: String, val carpeta: Boolean, val tamano: Long, val modificado: Long = 0)

val EXTENSIONES_MEDIA = setOf(
    "mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "m2ts", "wmv", "flv", "3gp", "mpg", "mpeg",
    "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma",
)

val EXTENSIONES_IMAGEN = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "bmp", "ico", "dng")

fun esImagen(nombre: String) = nombre.substringAfterLast('.', "").lowercase() in EXTENSIONES_IMAGEN

/** Lo que la app muestra en las carpetas: audio, video e imágenes. */
fun esMedia(nombre: String) = nombre.substringAfterLast('.', "").lowercase().let { it in EXTENSIONES_MEDIA || it in EXTENSIONES_IMAGEN }

/** Audio o video: lo que va al reproductor (las imágenes van al visor). */
fun esReproducible(nombre: String) = nombre.substringAfterLast('.', "").lowercase() in EXTENSIONES_MEDIA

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
    private val sesiones = HashMap<String, Session>()
    private val discos = HashMap<String, DiskShare>()

    fun uri(host: String, share: String, ruta: String): Uri = Uri.Builder().scheme("smb").authority(host)
        .appendPath(share).apply { ruta.split('/').filter { it.isNotEmpty() }.forEach { appendPath(it) } }.build()

    /** (share conectado, ruta dentro del share con `\`). */
    fun ubicar(ctx: Context, uri: Uri): Pair<DiskShare, String> {
        val seg = uri.pathSegments
        return disco(ctx, uri.authority!!, seg[0]) to seg.drop(1).joinToString("\\")
    }

    /** Una sesión por equipo; las credenciales salen de la carpeta guardada para ese host. */
    @Synchronized
    private fun sesion(ctx: Context, host: String, share: String): Session {
        val clave = host.lowercase()
        sesiones[clave]?.takeIf { it.connection.isConnected }?.let { return it }
        val guardados = Servidores.leer(ctx).filter { it.host.equals(host, true) }
        val s = guardados.firstOrNull { it.share.equals(share, true) } ?: guardados.firstOrNull()
        val auth = if (s == null || s.usuario.isBlank()) AuthenticationContext.guest()
        else {
            // "DOMINIO\usuario" o "usuario"
            val (dominio, usuario) = s.usuario.split('\\', limit = 2).let { if (it.size == 2) it[0] to it[1] else null to it[0] }
            AuthenticationContext(usuario, s.clave.toCharArray(), dominio)
        }
        // "host" o "host:puerto" (un NAS o Samba que no escucha en el 445)
        val puerto = host.substringAfter(':', "").toIntOrNull() ?: 445
        return cliente.connect(host.substringBefore(':'), puerto).authenticate(auth).also { sesiones[clave] = it }
    }

    @Synchronized
    fun disco(ctx: Context, host: String, share: String): DiskShare {
        val clave = "$host/$share".lowercase()
        discos[clave]?.takeIf { it.isConnected }?.let { return it }
        return (sesion(ctx, host, share).connectShare(share) as DiskShare).also { discos[clave] = it }
    }

    /** Las carpetas compartidas de disco del equipo, sin las administrativas (C$, ADMIN$…). */
    fun compartidas(ctx: Context, host: String): List<String> = conReconexion {
        ServerService(SMBTransportFactories.SRVSVC.getTransport(sesion(ctx, host, "")))
            .shares1.filter { it.type and 0xFF == 0 && !it.netName.endsWith("$") }
            .map { it.netName }.sortedBy { it.lowercase() }
    }

    fun listar(ctx: Context, host: String, share: String, ruta: String): List<Entrada> = conReconexion {
        disco(ctx, host, share).list(ruta.replace('/', '\\'))
            .filter { it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") }
            .map {
                Entrada(it.fileName, it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L, it.endOfFile, it.lastWriteTime.toEpochMillis())
            }
            .sortedWith(compareBy({ !it.carpeta }, { it.nombre.lowercase() }))
    }

    /**
     * La PC puede cerrar la sesión por su cuenta (inactividad, reinicio, Wi-Fi que se cayó) y las conexiones guardadas
     * quedan inservibles ("DiskShare has already been closed"). Si pasa, se olvidan y se reintenta una vez.
     */
    fun <T> conReconexion(bloque: () -> T): T = try {
        bloque()
    } catch (e: Exception) {
        if (!conexionCaida(e)) throw e
        olvidarConexiones()
        bloque()
    }

    fun conexionCaida(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
        it.message.orEmpty().contains("closed", true) || it is com.hierynomus.protocol.transport.TransportException ||
            it is java.net.SocketException || it is java.io.EOFException
    }

    @Synchronized
    fun olvidarConexiones() {
        discos.clear()
        sesiones.clear()
    }

    fun abrirArchivo(share: DiskShare, ruta: String): File = share.openFile(
        ruta, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null
    )

    /** Los subtítulos que acompañan a un video en su carpeta del servidor, como URIs smb. */
    fun subtitulos(ctx: Context, video: Uri): List<Pair<Uri, SubtituloHermano>> {
        val seg = video.pathSegments
        val dir = seg.drop(1).dropLast(1).joinToString("/")
        val nombres = listar(ctx, video.authority!!, seg[0], dir).filter { !it.carpeta }.map { it.nombre }
        return subtitulosDe(seg.last(), nombres).map { uri(video.authority!!, seg[0], "$dir/${it.archivo}") to it }
    }
}
