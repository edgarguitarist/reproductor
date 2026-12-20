package com.edgarguitarist.reproductor

enum class Criterio(val texto: String) { NOMBRE("Nombre"), FECHA("Fecha"), TAMANO("Tamaño"), DURACION("Duración") }

data class Orden(val criterio: Criterio = Criterio.NOMBRE, val descendente: Boolean = false)

/**
 * Compara nombres como una persona: "Cap 2" antes que "Cap 10", sin importar mayúsculas.
 * Sin esto las series quedan Cap 1, Cap 10, Cap 11, Cap 2…
 */
fun compararNatural(a: String, b: String): Int {
    val x = trozos(a.lowercase())
    val y = trozos(b.lowercase())
    for (i in 0 until minOf(x.size, y.size)) {
        val p = x[i]
        val q = y[i]
        val c = if (p[0].isDigit() && q[0].isDigit()) {
            val m = p.trimStart('0')
            val n = q.trimStart('0')
            if (m.length != n.length) m.length - n.length else m.compareTo(n)
        } else p.compareTo(q)
        if (c != 0) return c
    }
    return x.size - y.size
}

private fun trozos(s: String): List<String> = Regex("\\d+|\\D+").findAll(s).map { it.value }.toList()

/** Ordena por el criterio elegido; a igualdad (o sin dato), por nombre natural. */
fun <T> List<T>.ordenadoPor(o: Orden, nombre: (T) -> String, fecha: (T) -> Long, tamano: (T) -> Long, duracion: (T) -> Long): List<T> {
    val porNombre = Comparator<T> { a, b -> compararNatural(nombre(a), nombre(b)) }
    val c: Comparator<T> = when (o.criterio) {
        Criterio.NOMBRE -> porNombre
        Criterio.FECHA -> compareBy(fecha).then(porNombre)
        Criterio.TAMANO -> compareBy(tamano).then(porNombre)
        Criterio.DURACION -> compareBy(duracion).then(porNombre)
    }
    return sortedWith(if (o.descendente) c.reversed() else c)
}
