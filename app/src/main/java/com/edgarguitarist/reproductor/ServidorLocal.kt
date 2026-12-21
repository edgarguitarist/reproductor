package com.edgarguitarist.reproductor

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.hierynomus.smbj.share.File as SmbFile
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Una fuente legible por posición: lo que el servidor sirve a la tele. */
interface Origen : Closeable {
    val tam: Long
    /** Copia hasta [len] bytes desde [pos]; -1 al llegar al final. */
    fun leer(pos: Long, dst: ByteArray, off: Int, len: Int): Int
}

class OrigenMemoria(private val b: ByteArray) : Origen {
    override val tam get() = b.size.toLong()
    override fun leer(pos: Long, dst: ByteArray, off: Int, len: Int): Int {
        if (pos >= b.size) return -1
        val n = minOf(len, b.size - pos.toInt())
        System.arraycopy(b, pos.toInt(), dst, off, n)
        return n
    }
    override fun close() {}
}

class OrigenArchivo(f: File) : Origen {
    private val raf = RandomAccessFile(f, "r")
    override val tam = raf.length()
    override fun leer(pos: Long, dst: ByteArray, off: Int, len: Int): Int { raf.seek(pos); return raf.read(dst, off, len) }
    override fun close() = raf.close()
}

/** `content://` (por ejemplo "Abrir con" desde otro explorador). */
class OrigenContenido(ctx: Context, uri: Uri) : Origen {
    private val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("sin acceso a $uri")
    private val canal = FileInputStream(pfd.fileDescriptor).channel
    override val tam = pfd.statSize
    override fun leer(pos: Long, dst: ByteArray, off: Int, len: Int) = canal.read(ByteBuffer.wrap(dst, off, len), pos)
    override fun close() { canal.close(); pfd.close() }
}

/** Un archivo SMB leído con [LectorSmb]: varios bloques en vuelo para que la tele no espere a la red. */
class OrigenSmb(ctx: Context, uri: Uri) : Origen {
    private val f: SmbFile
    private val lector: LectorSmb
    override val tam: Long
    init {
        val (share, ruta) = Smb.ubicar(ctx, uri)
        f = Smb.conReconexion { Smb.abrirArchivo(Smb.ubicar(ctx, uri).first, ruta) }
        tam = f.fileInformation.standardInformation.endOfFile
        lector = LectorSmb(f, tam, LectorSmb.bloquePara(share.treeConnect.session.connection.negotiatedProtocol.maxReadSize))
    }
    override fun leer(pos: Long, dst: ByteArray, off: Int, len: Int) = lector.leer(pos, dst, off, len)
    override fun close() { lector.close(); try { f.close() } catch (_: Exception) {} }
}

class Servido(val mime: String, val abrir: () -> Origen)

fun mimeDe(nombre: String) = when (nombre.substringAfterLast('.', "").lowercase()) {
    "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"
    "mov" -> "video/quicktime"; "ts", "m2ts" -> "video/mp2t"; "mpg", "mpeg" -> "video/mpeg"; "3gp" -> "video/3gpp"
    "wmv" -> "video/x-ms-wmv"; "flv" -> "video/x-flv"
    "mp3" -> "audio/mpeg"; "flac" -> "audio/flac"; "m4a" -> "audio/mp4"; "aac" -> "audio/aac"
    "ogg", "opus" -> "audio/ogg"; "wav" -> "audio/wav"; "wma" -> "audio/x-ms-wma"
    "vtt" -> "text/vtt"
    else -> "application/octet-stream"
}

private fun origenDe(ctx: Context, uri: Uri): Origen = when (uri.scheme) {
    "smb" -> OrigenSmb(ctx, uri)
    "file" -> OrigenArchivo(File(uri.path!!))
    else -> OrigenContenido(ctx, uri)
}

/** El archivo tal cual (video o audio). */
fun servidoDe(ctx: Context, uri: Uri) = Servido(
    if (uri.scheme == "content") ctx.contentResolver.getType(uri) ?: "video/mp4" else mimeDe(uri.lastPathSegment.orEmpty()),
) { origenDe(ctx, uri) }

/** Un subtítulo convertido a WebVTT al pedirlo (así no se leen todos los de la lista de entrada). */
fun servidoSubtitulo(ctx: Context, uri: Uri) = Servido("text/vtt") {
    origenDe(ctx, uri).use { o ->
        val b = ByteArray(o.tam.toInt())
        var n = 0
        while (n < b.size) { val r = o.leer(n.toLong(), b, n, b.size - n); if (r <= 0) break; n += r }
        OrigenMemoria(aVtt(uri.lastPathSegment.orEmpty(), b.copyOf(n)).toByteArray())
    }
}

/**
 * Rango pedido en `Range: bytes=…` → (inicio, fin) incluidos; null si no hay cabecera.
 * Lanza IllegalArgumentException si no se puede satisfacer (416).
 */
fun rangoDe(cabecera: String?, total: Long): Pair<Long, Long>? {
    if (cabecera == null || !cabecera.startsWith("bytes=")) return null
    val r = cabecera.removePrefix("bytes=").substringBefore(',').trim()
    val a = r.substringBefore('-').trim(); val b = r.substringAfter('-', "").trim()
    val (ini, fin) = when {
        a.isEmpty() -> (total - (b.toLongOrNull() ?: throw IllegalArgumentException())).coerceAtLeast(0) to total - 1
        else -> (a.toLongOrNull() ?: throw IllegalArgumentException()) to (b.toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1))
    }
    require(ini in 0..fin && ini < total)
    return ini to fin
}

/**
 * Servidor HTTP mínimo en la IP Wi-Fi del teléfono para que la tele (Cast) lea los archivos: GET/HEAD, Range, CORS.
 * Solo sirve lo registrado con [registrar]; vive hasta [detener].
 */
object ServidorLocal {
    private val tabla = ConcurrentHashMap<String, Servido>()
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "servidor-local").apply { isDaemon = true } }
    private var socket: ServerSocket? = null
    private var base: String? = null

    /** URL base (`http://ip:puerto`) o null si no hay Wi-Fi. */
    @Synchronized
    fun iniciar(ctx: Context): String? {
        if (socket != null) return base
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        // La red Wi-Fi y no "la activa": con una VPN o si Android prefiere los datos, la activa tiene una IP que la tele no ve.
        @Suppress("DEPRECATION")
        val red = cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } == true
        } ?: cm.activeNetwork
        val ip = red?.let(cm::getLinkProperties)?.linkAddresses?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress } ?: return null
        val s = ServerSocket(0, 50, ip)
        socket = s
        base = "http://${ip.hostAddress}:${s.localPort}"
        pool.execute {
            try { while (true) { val c = s.accept(); pool.execute { atender(c) } } } catch (_: IOException) {}
        }
        return base
    }

    fun limpiar() = tabla.clear()

    /** Registra [s] y devuelve su URL; [ext] va al final para que el receptor reconozca el tipo. */
    fun registrar(ext: String, s: Servido): String {
        val t = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        tabla[t] = s
        return "$base/$t.$ext"
    }

    @Synchronized
    fun detener() {
        try { socket?.close() } catch (_: IOException) {}
        socket = null; base = null; tabla.clear()
    }

    private fun leerLinea(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) throw IOException("línea larga")
            sb.append(c.toChar())
        }
    }

    private fun atender(c: Socket) {
        try {
            c.soTimeout = 60_000; c.tcpNoDelay = true
            val inp = BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
            while (true) {
                val linea = leerLinea(inp) ?: break
                val p = linea.split(' ')
                if (p.size < 3) break
                val cab = HashMap<String, String>()
                while (true) {
                    val l = leerLinea(inp) ?: break
                    if (l.isEmpty()) break
                    cab[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
                }
                if (!responder(out, p[0], p[1].substringBefore('?'), cab) || cab["connection"].equals("close", true)) break
            }
        } catch (e: Exception) { // también las de smbj, que no son IOException: sin esto un corte de la PC cierra la app
            android.util.Log.w("Reproductor", "Se cortó el envío a la tele", e)
        } finally { try { c.close() } catch (_: IOException) {} }
    }

    private fun cabeceras(out: OutputStream, codigo: String, largo: Long, extra: String = "") {
        out.write(
            ("HTTP/1.1 $codigo\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                "Access-Control-Allow-Headers: Range, Content-Type\r\nAccess-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n" +
                "Accept-Ranges: bytes\r\nContent-Length: $largo\r\nConnection: keep-alive\r\n$extra\r\n").toByteArray(),
        )
    }

    /** false = cerrar la conexión. */
    private fun responder(out: OutputStream, metodo: String, ruta: String, cab: Map<String, String>): Boolean {
        if (metodo == "OPTIONS") { cabeceras(out, "204 No Content", 0); out.flush(); return true }
        if (metodo != "GET" && metodo != "HEAD") { cabeceras(out, "405 Method Not Allowed", 0); out.flush(); return true }
        val servido = tabla[ruta.removePrefix("/").substringBefore('.')]
        if (servido == null) { cabeceras(out, "404 Not Found", 0); out.flush(); return true }
        val origen = try { servido.abrir() } catch (e: Exception) { cabeceras(out, "502 Bad Gateway", 0); out.flush(); return true }
        origen.use { o ->
            val rango = try { rangoDe(cab["range"], o.tam) } catch (e: IllegalArgumentException) {
                cabeceras(out, "416 Range Not Satisfiable", 0, "Content-Range: bytes */${o.tam}\r\n"); out.flush(); return true
            }
            val (ini, fin) = rango ?: (0L to o.tam - 1)
            val largo = if (o.tam == 0L) 0 else fin - ini + 1
            cabeceras(
                out, if (rango != null) "206 Partial Content" else "200 OK", largo,
                "Content-Type: ${servido.mime}\r\n" + if (rango != null) "Content-Range: bytes $ini-$fin/${o.tam}\r\n" else "",
            )
            if (metodo == "GET") {
                val buf = ByteArray(256 * 1024)
                var pos = ini
                while (pos <= fin && largo > 0) {
                    val n = o.leer(pos, buf, 0, minOf(buf.size.toLong(), fin - pos + 1).toInt())
                    if (n <= 0) { out.flush(); return false } // el archivo cambió: no se puede completar el Content-Length
                    out.write(buf, 0, n); pos += n
                }
            }
            out.flush()
        }
        return true
    }
}
