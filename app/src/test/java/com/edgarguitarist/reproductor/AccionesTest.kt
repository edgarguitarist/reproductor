package com.edgarguitarist.reproductor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccionesTest {
    @Test fun renombraSubtitulosConservandoSufijo() {
        val r = renombrarConSubtitulos("peli.mkv", "nueva.mkv", listOf("peli.mkv", "peli.srt", "peli.es.srt", "otra.srt", "peli2.srt"))
        assertEquals(listOf("peli.mkv" to "nueva.mkv", "peli.srt" to "nueva.srt", "peli.es.srt" to "nueva.es.srt"), r)
    }

    @Test fun sinSubtitulosSoloElArchivo() {
        assertEquals(listOf("a.mp3" to "b.mp3"), renombrarConSubtitulos("a.mp3", "b.mp3", listOf("a.mp3")))
    }

    @Test fun validaNombres() {
        assertTrue(nombreValido("Mi video 2"))
        assertFalse(nombreValido("  "))
        assertFalse(nombreValido("a/b"))
        assertFalse(nombreValido("a?b"))
    }
}
