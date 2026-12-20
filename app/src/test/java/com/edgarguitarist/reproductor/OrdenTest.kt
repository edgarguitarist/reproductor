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

    @Test
    fun criteriosNuevos() {
        fun o(c: Criterio, desc: Boolean = false) = lista.ordenadoPor(
            Orden(c, desc), { it.n }, { 0 }, { 0 }, { 0 },
            tiempo = { it.t }, estado = { (it.f % 2).toInt() }, tipo = { it.n.substringAfterLast('.') + it.f }, ruta = { "d" + (5 - it.f) },
            resolucion = { it.t / 100 },
        ).map { it.n }
        assertEquals(listOf("Cap 02b.mkv", "Cap 10.mkv", "Cap 1.mkv", "cap 2.mkv"), o(Criterio.TIEMPO))
        assertEquals(listOf("cap 2.mkv", "Cap 1.mkv", "Cap 10.mkv", "Cap 02b.mkv"), o(Criterio.TIEMPO, true))
        // estado 0 (pares) antes que 1; dentro, por nombre
        assertEquals(listOf("Cap 1.mkv", "Cap 02b.mkv", "cap 2.mkv", "Cap 10.mkv"), o(Criterio.ESTADO))
        assertEquals(listOf("cap 2.mkv", "Cap 1.mkv", "Cap 10.mkv", "Cap 02b.mkv"), o(Criterio.TIPO))
        assertEquals(listOf("Cap 02b.mkv", "Cap 10.mkv", "Cap 1.mkv", "cap 2.mkv"), o(Criterio.RUTA))
        assertEquals(listOf("Cap 02b.mkv", "Cap 10.mkv", "Cap 1.mkv", "cap 2.mkv"), o(Criterio.RESOLUCION))
    }

    @Test
    fun arbolDeCarpetas() {
        fun m(r: String) = Medio(r, r.substringAfterLast('/'), 10, 0, true, 0)
        val todos = listOf(m("/s/DCIM/a.mp4"), m("/s/DCIM/Cam/b.mp4"), m("/s/DCIM/Cam/c.mp4"), m("/s/x.mp3"), m("/s/DCIM2/d.mp4"))
        val (subs, files) = hijosArbol(todos, "/s")
        assertEquals(listOf("DCIM" to 3, "DCIM2" to 1), subs.map { it.nombre to it.cantidad })
        assertEquals(listOf("x.mp3"), files.map { it.nombre })
        val (subs2, files2) = hijosArbol(todos, "/s/DCIM")
        assertEquals(listOf("/s/DCIM/Cam" to 2), subs2.map { it.ruta to it.cantidad })
        assertEquals(listOf("a.mp4"), files2.map { it.nombre })
    }
}
