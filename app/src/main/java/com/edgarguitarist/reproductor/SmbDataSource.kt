package com.edgarguitarist.reproductor

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.hierynomus.smbj.share.File
import java.io.IOException

/** Lee `smb://` para ExoPlayer, con lecturas de hasta 1 MiB para no pagar la latencia de red por cada pedazo chico. */
@UnstableApi
class SmbDataSource(private val ctx: Context) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var archivo: File? = null
    private var memoria: ByteArray? = null // subtítulo ya convertido a UTF-8
    private var abierto = false
    private var pos = 0L
    private var restantes = 0L
    private var buf = ByteArray(0)
    private var bufIni = 0L
    private var bufLen = 0

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        try {
            val (share, ruta, f) = Smb.conReconexion {
                val (s, r) = Smb.ubicar(ctx, dataSpec.uri)
                Triple(s, r, Smb.abrirArchivo(s, r))
            }
            archivo = f
            var total = f.fileInformation.standardInformation.endOfFile
            if (esSubtitulo(ruta)) {
                val crudo = ByteArray(total.toInt())
                var leido = 0
                while (leido < crudo.size) {
                    val n = f.read(crudo, leido.toLong(), leido, crudo.size - leido)
                    if (n <= 0) break
                    leido += n
                }
                memoria = aUtf8(crudo.copyOf(leido)).also { total = it.size.toLong() }
            } else {
                val max = share.treeConnect.session.connection.negotiatedProtocol.maxReadSize
                buf = ByteArray(minOf(1 shl 20, max))
            }
            if (dataSpec.position > total) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            pos = dataSpec.position
            restantes = if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, total - pos) else total - pos
            bufLen = 0
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) { // smbj lanza SMBApiException (runtime) si no existe, no hay permiso, etc.
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
        abierto = true
        transferStarted(dataSpec)
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else restantes
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (restantes == 0L) return C.RESULT_END_OF_INPUT
        val mem = memoria
        val n: Int
        if (mem != null) {
            n = minOf(length.toLong(), restantes).toInt()
            System.arraycopy(mem, pos.toInt(), buffer, offset, n)
        } else {
            if (pos < bufIni || pos >= bufIni + bufLen) {
                bufIni = pos
                bufLen = try {
                    archivo!!.read(buf, pos, 0, minOf(buf.size.toLong(), restantes).toInt())
                } catch (e: Exception) {
                    throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                }
                if (bufLen <= 0) return C.RESULT_END_OF_INPUT
            }
            n = minOf(length.toLong(), restantes, bufIni + bufLen - pos).toInt()
            System.arraycopy(buf, (pos - bufIni).toInt(), buffer, offset, n)
        }
        pos += n
        restantes -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        try { archivo?.close() } catch (_: Exception) {}
        archivo = null
        memoria = null
        bufLen = 0
        if (abierto) { abierto = false; transferEnded() }
        uri = null
    }
}

/** `smb://` va a [SmbDataSource]; lo demás (content, file, http) a la fuente por defecto de Media3. */
@UnstableApi
class Fuente(ctx: Context) : DataSource {
    private val smb = SmbDataSource(ctx)
    private val resto = DefaultDataSource(ctx, true)
    private var actual: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        smb.addTransferListener(transferListener)
        resto.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val fuente = when {
            uri.scheme == "smb" -> smb
            // Un subtítulo del teléfono: se lee entero y se pasa a UTF-8, igual que los de red.
            uri.scheme == "file" && esSubtitulo(uri.path.orEmpty()) ->
                ByteArrayDataSource(aUtf8(java.io.File(uri.path!!).readBytes()))
            else -> resto
        }
        actual = fuente
        return fuente.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = actual!!.read(buffer, offset, length)
    override fun getUri(): Uri? = actual?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = actual?.responseHeaders ?: emptyMap()
    override fun close() { actual?.close(); actual = null }
}
