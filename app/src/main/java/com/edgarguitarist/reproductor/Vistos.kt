package com.edgarguitarist.reproductor

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Avance { NUEVO, SIN_VER, A_MEDIAS, VISTO }

data class EstadoVisto(val avance: Avance, val posicion: Long, val duracion: Long) {
    /** Fracción vista (0..1), solo si está a medias y se conoce la duración. */
    val fraccion: Float? get() = if (avance == Avance.A_MEDIAS && duracion > 0) (posicion.toFloat() / duracion).coerceIn(0f, 1f) else null
}

/** Lógica pura (sin Context) para poder probarla en JVM. */
object VistosLogica {
    const val SEMANA_MS = 7L * 24 * 3600 * 1000

    /** Cuenta como visto si ya solo faltan menos de max(30 s, 5 %). Sin duración conocida, nunca. */
    fun esFinal(pos: Long, dur: Long): Boolean = dur > 0 && pos >= dur - maxOf(30_000L, dur / 20)

    fun clasificar(pos: Long, vistoEn: Long, modificado: Long, ahora: Long): Avance = when {
        vistoEn > 0 -> Avance.VISTO
        pos > 0 -> Avance.A_MEDIAS
        modificado > 0 && ahora - modificado < SEMANA_MS -> Avance.NUEVO
        else -> Avance.SIN_VER
    }

    fun tiempo(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun texto(e: EstadoVisto): String? = when (e.avance) {
        Avance.VISTO -> "Visto"
        Avance.A_MEDIAS -> if (e.duracion > 0) "${tiempo(e.posicion)} de ${tiempo(e.duracion)}" else tiempo(e.posicion)
        Avance.NUEVO -> "Nuevo"
        Avance.SIN_VER -> null
    }

    fun resumen(avances: List<Avance>): String? {
        val n = avances.count { it == Avance.NUEVO }
        val m = avances.count { it == Avance.A_MEDIAS }
        return listOfNotNull(
            if (n > 0) "$n ${if (n == 1) "nuevo" else "nuevos"}" else null,
            if (m > 0) "$m a medias" else null,
        ).joinToString(" · ").ifEmpty { null }
    }
}

/** Qué se ha visto, por URI. Posiciones siguen en "posiciones"; duración y "visto" en "vistos". */
object Vistos {
    private fun pos(ctx: Context) = ctx.getSharedPreferences("posiciones", Context.MODE_PRIVATE)
    private fun meta(ctx: Context) = ctx.getSharedPreferences("vistos", Context.MODE_PRIVATE)

    fun posicion(ctx: Context, uri: Uri): Long = pos(ctx).getLong(uri.toString(), 0)

    fun estado(ctx: Context, uri: Uri, duracionConocida: Long = 0, modificado: Long = 0): EstadoVisto {
        val k = uri.toString()
        val m = meta(ctx)
        val p = pos(ctx).getLong(k, 0)
        val dur = m.getLong("d:$k", 0).takeIf { it > 0 } ?: duracionConocida
        return EstadoVisto(VistosLogica.clasificar(p, m.getLong("v:$k", 0), modificado, System.currentTimeMillis()), p, dur)
    }

    fun marcar(ctx: Context, uri: Uri, visto: Boolean) {
        val k = uri.toString()
        meta(ctx).edit().apply { if (visto) putLong("v:$k", System.currentTimeMillis()) else remove("v:$k") }.apply()
        pos(ctx).edit().remove(k).apply()
    }

    fun guardarDuracion(ctx: Context, uri: Uri, dur: Long) {
        if (dur > 0) meta(ctx).edit().putLong("d:$uri", dur).apply()
    }

    /**
     * Lo llama el reproductor al salir, saltar o terminar. [dur] 0 = usar la guardada.
     * Si llegó al final (o [terminado]) queda visto y sin posición; si se ve a medias, deja de estar visto.
     */
    fun registrar(ctx: Context, uri: Uri, posicion: Long, dur: Long, terminado: Boolean) {
        guardarDuracion(ctx, uri, dur)
        val d = dur.takeIf { it > 0 } ?: meta(ctx).getLong("d:$uri", 0)
        if (terminado || VistosLogica.esFinal(posicion, d)) marcar(ctx, uri, true)
        else if (posicion > 5_000) {
            meta(ctx).edit().remove("v:$uri").apply()
            pos(ctx).edit().putLong(uri.toString(), posicion).apply()
        } else if (posicion > 0 && meta(ctx).getLong("v:$uri", 0) == 0L) pos(ctx).edit().putLong(uri.toString(), posicion).apply()
    }

    fun renombrar(ctx: Context, viejo: Uri, nuevo: Uri) {
        for ((p, claves) in listOf(pos(ctx) to listOf(""), meta(ctx) to listOf("d:", "v:"))) {
            val e = p.edit()
            for (c in claves) {
                val v = p.getLong("$c$viejo", 0)
                if (v > 0) e.remove("$c$viejo").putLong("$c$nuevo", v)
            }
            e.apply()
        }
    }

    fun olvidar(ctx: Context, uri: Uri) {
        pos(ctx).edit().remove(uri.toString()).apply()
        meta(ctx).edit().remove("d:$uri").remove("v:$uri").apply()
    }

    fun texto(e: EstadoVisto): String? = VistosLogica.texto(e)
}

/** [archivos]: uri y fecha de modificación (ms). Ej.: "3 nuevos · 2 a medias". */
fun resumenCarpeta(ctx: Context, archivos: List<Pair<Uri, Long>>): String? =
    VistosLogica.resumen(archivos.map { (u, mod) -> Vistos.estado(ctx, u, 0, mod).avance })

@Composable
fun MarcaVisto(estado: EstadoVisto, modifier: Modifier = Modifier) {
    val (texto, color) = when (estado.avance) {
        Avance.NUEVO -> "NUEVO" to Color(0xFFF97316)
        Avance.VISTO -> "✓ VISTO" to Color(0xCC1F2937)
        else -> return
    }
    Text(
        texto, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 5.dp, vertical = 2.dp),
    )
}
