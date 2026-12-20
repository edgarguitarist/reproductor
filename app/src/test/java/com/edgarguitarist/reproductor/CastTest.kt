package com.edgarguitarist.reproductor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CastTest {
    @Test
    fun srtPasaAVtt() {
        val vtt = srtAVtt("\uFEFF1\r\n00:00:01,500 --> 00:00:03,000\r\nHola, mundo\r\n\r\n")
        assertEquals("WEBVTT\n\n1\n00:00:01.500 --> 00:00:03.000\nHola, mundo\n\n\n", vtt) // la línea vacía final del srt se conserva
    }

    @Test
    fun windows1252SeConvierteAntesDeVtt() {
        val crudo = "1\n00:00:01,000 --> 00:00:02,000\nAño\n".toByteArray(charset("windows-1252"))
        assertEquals(true, "Año" in aVtt("a.srt", crudo))
    }

    @Test
    fun assPasaAVttSinEstilos() {
        val ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:05.50,0:00:07.00,Default,,0,0,0,,{\\i1}Hola, tú\\Nadiós\n" +
            "Dialogue: 0,0:00:01.00,0:00:02.25,Default,,0,0,0,,Primero\n"
        assertEquals(
            "WEBVTT\n\n00:00:01.000 --> 00:00:02.250\nPrimero\n\n00:00:05.500 --> 00:00:07.000\nHola, tú\nadiós\n\n",
            assAVtt(ass),
        )
    }

    @Test
    fun rangos() {
        assertNull(rangoDe(null, 1000))
        assertEquals(0L to 99L, rangoDe("bytes=0-99", 1000))
        assertEquals(500L to 999L, rangoDe("bytes=500-", 1000))
        assertEquals(900L to 999L, rangoDe("bytes=-100", 1000))
        assertEquals(0L to 999L, rangoDe("bytes=0-5000", 1000))
        assertThrows(IllegalArgumentException::class.java) { rangoDe("bytes=1000-", 1000) }
        assertThrows(IllegalArgumentException::class.java) { rangoDe("bytes=9-3", 1000) }
    }
}
