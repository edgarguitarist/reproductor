package com.edgarguitarist.reproductor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VistosTest {
    private val ahora = 1_000_000_000_000L
    private val dia = 24L * 3600 * 1000

    @Test fun clasifica() {
        assertEquals(Avance.NUEVO, VistosLogica.clasificar(0, 0, ahora - 2 * dia, ahora))
        assertEquals(Avance.SIN_VER, VistosLogica.clasificar(0, 0, ahora - 8 * dia, ahora))
        assertEquals(Avance.SIN_VER, VistosLogica.clasificar(0, 0, 0, ahora))
        assertEquals(Avance.A_MEDIAS, VistosLogica.clasificar(5000, 0, ahora - dia, ahora))
        assertEquals(Avance.VISTO, VistosLogica.clasificar(0, 123, ahora - dia, ahora))
    }

    @Test fun umbralDeVisto() {
        val h = 2 * 3600_000L // 5 % = 6 min
        assertTrue(VistosLogica.esFinal(h - 6 * 60_000, h))
        assertFalse(VistosLogica.esFinal(h - 6 * 60_000 - 1, h))
        val corto = 120_000L // manda el mínimo de 30 s
        assertTrue(VistosLogica.esFinal(corto - 30_000, corto))
        assertFalse(VistosLogica.esFinal(corto - 31_000, corto))
        assertFalse(VistosLogica.esFinal(10_000_000, 0))
    }

    @Test fun textos() {
        assertEquals("23:10 de 1:42:00", VistosLogica.texto(EstadoVisto(Avance.A_MEDIAS, 1_390_000, 6_120_000)))
        assertEquals("Visto", VistosLogica.texto(EstadoVisto(Avance.VISTO, 0, 0)))
        assertNull(VistosLogica.texto(EstadoVisto(Avance.SIN_VER, 0, 0)))
        assertEquals(0.5f, EstadoVisto(Avance.A_MEDIAS, 50, 100).fraccion)
        assertNull(EstadoVisto(Avance.VISTO, 0, 100).fraccion)
    }

    @Test fun resumen() {
        assertEquals("3 nuevos · 2 a medias", VistosLogica.resumen(List(3) { Avance.NUEVO } + List(2) { Avance.A_MEDIAS }))
        assertEquals("1 nuevo", VistosLogica.resumen(listOf(Avance.NUEVO, Avance.VISTO)))
        assertNull(VistosLogica.resumen(listOf(Avance.VISTO, Avance.SIN_VER)))
    }
}
