package com.edgarguitarist.reproductor

import com.hierynomus.smbj.share.File
import java.io.Closeable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Lee un archivo SMB con varios bloques pedidos por adelantado, cada uno en su hilo. Con un solo pedido a la vez,
 * cada bloque paga la ida y vuelta por el Wi-Fi y la red queda ociosa mientras tanto; con varios en vuelo la línea
 * no se vacía. smbj reparte los pedidos de distintos hilos por la misma conexión.
 *
 * Pensado para lectura secuencial (reproducir, copiar): un salto descarta lo pedido y vuelve a llenar desde ahí.
 * No es seguro usar la misma instancia desde varios hilos.
 */
class LectorSmb(
    private val f: File,
    val tam: Long,
    private val bloque: Int,
    private val enVuelo: Int = 6,
) : Closeable {
    private val pendientes = HashMap<Long, Future<ByteArray>>()
    private var actual: ByteArray? = null
    private var actualIdx = -1L

    private fun pedir(i: Long) {
        val ini = i * bloque
        if (ini >= tam || pendientes.containsKey(i)) return
        val n = minOf(bloque.toLong(), tam - ini).toInt()
        pendientes[i] = pool.submit<ByteArray> {
            val b = ByteArray(n)
            var leido = 0
            while (leido < n) {
                val r = f.read(b, ini + leido, leido, n - leido)
                if (r <= 0) break
                leido += r
            }
            if (leido < n) b.copyOf(leido) else b
        }
    }

    /** Copia en [dst] lo que haya desde [pos] (como mucho [len] bytes, sin cruzar de bloque). -1 = fin del archivo. */
    fun leer(pos: Long, dst: ByteArray, off: Int, len: Int): Int {
        if (pos >= tam) return -1
        val i = pos / bloque
        if (i != actualIdx) {
            // Lo pedido que ya no sirve (quedó atrás, o se saltó lejos) se suelta; termina solo en su hilo.
            pendientes.keys.filter { it < i || it >= i + enVuelo }.forEach { pendientes.remove(it)?.cancel(false) }
            for (k in i until i + enVuelo) pedir(k)
            actual = try {
                pendientes.remove(i)!!.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
            actualIdx = i
            pedir(i + enVuelo)
        }
        val b = actual!!
        val desde = (pos - i * bloque).toInt()
        if (desde >= b.size) return -1
        val n = minOf(len, b.size - desde)
        System.arraycopy(b, desde, dst, off, n)
        return n
    }

    override fun close() {
        pendientes.values.forEach { it.cancel(false) }
        pendientes.clear()
        actual = null
    }

    companion object {
        private val pool = Executors.newCachedThreadPool { r -> Thread(r, "smb-lector").apply { isDaemon = true } }

        /** Bloque de 1 MiB, o menos si el servidor no acepta lecturas tan grandes. */
        fun bloquePara(maxRead: Int) = minOf(1 shl 20, maxRead)
    }
}
