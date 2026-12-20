package com.edgarguitarist.reproductor

import org.junit.Assert.assertTrue
import org.junit.Test

class ActualizadorTest {
    @Test
    fun comparaVersionesPorNumero() {
        assertTrue(Actualizador.comparar("0.1.10", "0.1.9") > 0)
        assertTrue(Actualizador.comparar("0.2", "0.1.9") > 0)
        assertTrue(Actualizador.comparar("0.1.0", "0.1") == 0)
        assertTrue(Actualizador.comparar("0.0.9", "0.1.0") < 0)
    }
}
