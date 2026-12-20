package com.edgarguitarist.reproductor

import org.junit.Assert.assertEquals
import org.junit.Test

class OrdenTest {
    private data class A(val n: String, val f: Long, val t: Long)
    private val lista = listOf(A("Cap 10.mkv", 3, 100), A("cap 2.mkv", 1, 300), A("Cap 1.mkv", 2, 200), A("Cap 02b.mkv", 4, 0))
    private fun ord(o: Orden) = lista.ordenadoPor(o, { it.n }, { it.f }, { it.t }, { 0 }).map { it.n }

    @Test
    fun nombreNatural() {
        assertEquals(listOf("Cap 1.mkv", "cap 2.mkv", "Cap 02b.mkv", "Cap 10.mkv"), ord(Orden()))
        assertEquals(listOf("Cap 10.mkv", "Cap 02b.mkv", "cap 2.mkv", "Cap 1.mkv"), ord(Orden(descendente = true)))
    }

    @Test
    fun fechaYTamano() {
        assertEquals(listOf("cap 2.mkv", "Cap 1.mkv", "Cap 10.mkv", "Cap 02b.mkv"), ord(Orden(Criterio.FECHA)))
        assertEquals(listOf("cap 2.mkv", "Cap 1.mkv", "Cap 10.mkv", "Cap 02b.mkv"), ord(Orden(Criterio.TAMANO, true)))
        // sin dato (duración 0 para todos) cae al orden por nombre
        assertEquals(ord(Orden()), ord(Orden(Criterio.DURACION)))
    }
}
