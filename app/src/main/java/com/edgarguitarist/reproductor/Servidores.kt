package com.edgarguitarist.reproductor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Un equipo SMB (Windows, NAS, Samba) y, si se quiere, una de sus carpetas compartidas. Usuario vacío = invitado. */
data class Servidor(val host: String, val share: String, val usuario: String = "", val clave: String = "") {
    val titulo get() = "\\\\$host" + if (share.isEmpty()) "" else "\\$share"
}

object Servidores {
    // shortcut: la clave va en texto plano en las preferencias privadas de la app; cifrarla con Keystore si se comparte el teléfono.
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("servidores", Context.MODE_PRIVATE)

    fun leer(ctx: Context): List<Servidor> {
        val arr = JSONArray(prefs(ctx).getString("lista", "[]"))
        return (0 until arr.length()).map { i ->
            arr.getJSONObject(i).run { Servidor(getString("host"), getString("share"), optString("usuario"), optString("clave")) }
        }
    }

    fun guardar(ctx: Context, lista: List<Servidor>) {
        val arr = JSONArray(lista.map {
            JSONObject().put("host", it.host).put("share", it.share).put("usuario", it.usuario).put("clave", it.clave)
        })
        prefs(ctx).edit().putString("lista", arr.toString()).apply()
    }
}
