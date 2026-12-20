package com.edgarguitarist.reproductor

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Un .srt del mismo directorio que pertenece al video; [etiqueta] es lo que va entre el nombre y `.srt` ("es", "en.forced"). */
data class SubtituloHermano(val archivo: String, val etiqueta: String?)

/**
 * Como MX Player: `peli.srt`, `peli.es.srt` o `peli.Spanish.srt` acompañan a `peli.mkv`.
 * El que no tiene etiqueta va primero (es el que se muestra por defecto).
 */
fun subtitulosDe(video: String, archivos: List<String>): List<SubtituloHermano> {
    val base = video.substringBeforeLast('.').lowercase()
    return archivos.filter { it.lowercase().endsWith(".srt") }
        .mapNotNull { nombre ->
            val sin = nombre.dropLast(4)
            when {
                sin.lowercase() == base -> SubtituloHermano(nombre, null)
                sin.lowercase().startsWith("$base.") -> SubtituloHermano(nombre, sin.substring(base.length + 1))
                else -> null
            }
        }
        .sortedWith(compareBy({ it.etiqueta != null }, { it.etiqueta?.lowercase() }))
}

/** Código de idioma si la etiqueta empieza con uno ("es", "spa", "en.forced"); si no, null. */
fun idiomaDe(etiqueta: String?): String? =
    etiqueta?.substringBefore('.')?.lowercase()?.takeIf { it.length in 2..3 && it.all(Char::isLetter) }

/**
 * Media3 lee los .srt sin BOM como UTF-8; los subtítulos en español suelen venir en Windows-1252
 * y saldrían con "Ã±" en vez de "ñ". Si no es UTF-8 válido, se convierte.
 */
fun aUtf8(datos: ByteArray): ByteArray {
    val bom16 = datos.size >= 2 && ((datos[0] == 0xFF.toByte() && datos[1] == 0xFE.toByte()) ||
        (datos[0] == 0xFE.toByte() && datos[1] == 0xFF.toByte()))
    if (bom16) return datos // Media3 detecta UTF-16 por el BOM
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(datos))
        datos
    } catch (_: CharacterCodingException) {
        String(datos, Charset.forName("windows-1252")).toByteArray(Charsets.UTF_8)
    }
}
