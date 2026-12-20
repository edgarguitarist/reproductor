package com.edgarguitarist.reproductor

/** El receptor de Cast solo entiende WebVTT: convierte lo que haya junto al video (srt, ass/ssa, vtt). */
fun aVtt(nombre: String, crudo: ByteArray): String {
    val bytes = aUtf8(crudo)
    val bom16 = bytes.size >= 2 && (bytes[0] == 0xFF.toByte() || bytes[0] == 0xFE.toByte()) && (bytes[1] == 0xFE.toByte() || bytes[1] == 0xFF.toByte())
    val texto = String(bytes, if (bom16) Charsets.UTF_16 else Charsets.UTF_8).removePrefix("\uFEFF")
    return when (nombre.substringAfterLast('.').lowercase()) {
        "srt" -> srtAVtt(texto)
        "ass", "ssa" -> assAVtt(texto)
        else -> if (texto.trimStart().startsWith("WEBVTT")) texto else "WEBVTT\n\n$texto"
    }
}

private val TIEMPO_SRT = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})""")

/** SRT → VTT: cabecera y la coma de los milisegundos pasa a punto (solo en las líneas de tiempo). */
fun srtAVtt(srt: String): String = buildString {
    append("WEBVTT\n\n")
    for (l in srt.removePrefix("\uFEFF").lineSequence()) {
        append(if ("-->" in l) TIEMPO_SRT.replace(l.trimEnd('\r'), "$1.$2") else l.trimEnd('\r')).append('\n')
    }
}

/** ASS/SSA → VTT: solo el texto de cada Dialogue, sin estilos ni etiquetas {…}. */
fun assAVtt(ass: String): String {
    var cols = emptyList<String>()
    val cues = ArrayList<Pair<String, String>>()
    for (l in ass.lineSequence()) {
        val t = l.trim()
        if (t.startsWith("Format:", true)) cols = t.substringAfter(':').split(',').map { it.trim().lowercase() }
        else if (t.startsWith("Dialogue:", true)) {
            val f = t.substringAfter(':').trimStart().split(',', limit = if (cols.isEmpty()) 10 else cols.size)
            val ini = cols.indexOf("start").takeIf { it >= 0 } ?: 1
            val fin = cols.indexOf("end").takeIf { it >= 0 } ?: 2
            val txt = cols.indexOf("text").takeIf { it >= 0 } ?: 9
            if (f.size <= maxOf(ini, fin, txt)) continue
            val texto = f[txt].replace(Regex("""\{[^}]*\}"""), "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()
            if (texto.isNotEmpty()) cues += tiempoAss(f[ini]) to "${tiempoAss(f[ini])} --> ${tiempoAss(f[fin])}\n$texto\n\n"
        }
    }
    return "WEBVTT\n\n" + cues.sortedBy { it.first }.joinToString("") { it.second }
}

/** "0:01:02.34" → "00:01:02.340". */
private fun tiempoAss(t: String): String {
    val p = t.trim().split(':')
    if (p.size != 3) return "00:00:00.000"
    val (s, c) = p[2].split('.').let { it[0] to it.getOrElse(1) { "0" } }
    return "${p[0].padStart(2, '0')}:${p[1].padStart(2, '0')}:${s.padStart(2, '0')}.${c.padEnd(3, '0').take(3)}"
}
