package com.edgarguitarist.reproductor

import android.content.Context

/** La carpeta de red (uri) donde está un archivo smb://equipo/compartida/…/archivo; null si no es de red. */
fun carpetaDeRed(uri: String): String? =
    uri.takeIf { it.startsWith("smb://") && it.removePrefix("smb://").count { c -> c == '/' } >= 2 }?.substringBeforeLast('/')

/** Cuántas veces se abrió algo en cada carpeta de red: las favoritas de la pestaña Red. Mover y Eliminar también actualizan estas prefs. */
object Visitas {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("visitas", Context.MODE_PRIVATE)

    fun sumar(ctx: Context, archivo: String) {
        val c = carpetaDeRed(archivo) ?: return
        sembrar(ctx)
        prefs(ctx).edit().putLong(c, prefs(ctx).getLong(c, 0) + 1).apply()
    }

    fun quitar(ctx: Context, carpeta: String) = prefs(ctx).edit().remove(carpeta).apply()

    /** Las carpetas, de la más usada a la menos. */
    fun leer(ctx: Context): List<String> {
        sembrar(ctx)
        return prefs(ctx).all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first }).map { it.first }
    }

    /** La primera vez se arma con lo que ya se vio, para no empezar en blanco. */
    private fun sembrar(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("sembrado")) return
        val vistos = ctx.getSharedPreferences("vistos", Context.MODE_PRIVATE).all.keys.map { it.removePrefix("d:").removePrefix("v:") } +
            ctx.getSharedPreferences("posiciones", Context.MODE_PRIVATE).all.keys + Historial.leer(ctx).map { it.uri.toString() }
        val ed = p.edit().putBoolean("sembrado", true)
        vistos.distinct().mapNotNull(::carpetaDeRed).groupingBy { it }.eachCount().forEach { (c, n) -> ed.putLong(c, n.toLong()) }
        ed.apply()
    }
}
