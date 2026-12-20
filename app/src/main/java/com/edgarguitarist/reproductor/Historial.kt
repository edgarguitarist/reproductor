package com.edgarguitarist.reproductor

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Lo último que se abrió, para la fila "Seguir viendo". */
data class Visto(val uri: Uri, val nombre: String)

object Historial {
    private const val MAX = 15
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("historial", Context.MODE_PRIVATE)

    fun leer(ctx: Context): List<Visto> {
        val arr = JSONArray(prefs(ctx).getString("lista", "[]"))
        return (0 until arr.length()).map { arr.getJSONObject(it).run { Visto(Uri.parse(getString("uri")), getString("nombre")) } }
    }

    fun anotar(ctx: Context, uri: Uri) {
        val nombre = Uri.decode(uri.lastPathSegment ?: uri.toString()).substringAfterLast('/')
        val lista = listOf(Visto(uri, nombre)) + leer(ctx).filter { it.uri != uri }
        prefs(ctx).edit().putString("lista", JSONArray(lista.take(MAX).map {
            JSONObject().put("uri", it.uri.toString()).put("nombre", it.nombre)
        }).toString()).apply()
    }

    fun renombrar(ctx: Context, viejo: Uri, nuevo: Uri) = guardar(ctx, leer(ctx).map { if (it.uri == viejo) it.copy(uri = nuevo) else it })

    fun quitar(ctx: Context, uri: Uri) = guardar(ctx, leer(ctx).filter { it.uri != uri })

    private fun guardar(ctx: Context, lista: List<Visto>) {
        prefs(ctx).edit().putString("lista", JSONArray(lista.map {
            JSONObject().put("uri", it.uri.toString()).put("nombre", it.nombre)
        }).toString()).apply()
    }

    /** Fracción vista (0..1) si se sabe la duración; la posición la guarda el reproductor. */
    fun progreso(ctx: Context, uri: Uri, duracion: Long): Float? {
        val pos = ctx.getSharedPreferences("posiciones", Context.MODE_PRIVATE).getLong(uri.toString(), 0)
        return if (pos > 0 && duracion > 0) (pos.toFloat() / duracion).coerceIn(0f, 1f) else null
    }
}
