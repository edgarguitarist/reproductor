package com.edgarguitarist.reproductor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitulosTest {
    @Test
    fun encuentraLosSrtDelMismoNombre() {
        val dir = listOf("Peli.2020.mkv", "peli.2020.es.srt", "Peli.2020.srt", "Peli.2020.en.forced.srt", "Otra.srt", "Peli.2020.nfo")
        assertEquals(
            listOf(
                SubtituloHermano("Peli.2020.srt", null),
                SubtituloHermano("Peli.2020.en.forced.srt", "en.forced"),
                SubtituloHermano("peli.2020.es.srt", "es"),
            ),
            subtitulosDe("Peli.2020.mkv", dir),
        )
        assertEquals(emptyList<SubtituloHermano>(), subtitulosDe("Peli.mkv", listOf("Peli2.srt", "Pelicula.srt")))
    }

    @Test
    fun otrosFormatosYMarca() {
        val dir = listOf("Cap 1.mkv", "Cap 1.es.ass", "Cap 1.srt", "Cap 1.en.vtt", "Cap 1.txt", "Cap 2.mkv")
        assertEquals(listOf("SRT", "VTT", "ASS"), formatosSubtitulos("Cap 1.mkv", dir))
        assertEquals("ass", subtitulosDe("Cap 1.mkv", dir).last().formato)
        assertEquals(emptyList<String>(), formatosSubtitulos("Cap 2.mkv", dir))
    }

    @Test
    fun idioma() {
        assertEquals("es", idiomaDe("es"))
        assertEquals("en", idiomaDe("EN.forced"))
        assertEquals(null, idiomaDe("Spanish"))
        assertEquals(null, idiomaDe(null))
    }

    @Test
    fun convierteWindows1252AUtf8() {
        val utf8 = "Año, canción".toByteArray(Charsets.UTF_8)
        assertArrayEquals(utf8, aUtf8(utf8))
        assertArrayEquals(utf8, aUtf8("Año, canción".toByteArray(charset("windows-1252"))))
    }
}
