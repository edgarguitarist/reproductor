package com.edgarguitarist.reproductor

import org.junit.Assert.assertEquals
import org.junit.Test

class CopiaTest {
    @Test fun parte() = assertEquals("peli.mkv.parte", nombreParte("peli.mkv"))
    @Test fun rutas() {
        assertEquals("a.mkv", rutaEn("", "a.mkv", '\\'))
        assertEquals("v\\x\\a.mkv", rutaEn("v\\x", "a.mkv", '\\'))
    }
}
