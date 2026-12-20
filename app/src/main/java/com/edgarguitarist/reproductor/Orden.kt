package com.edgarguitarist.reproductor

/** [asc] y [desc]: cómo se llama cada dirección para ese criterio. El orden de los cuatro primeros se guarda por número: no moverlos. */
enum class Criterio(val texto: String, val asc: String, val desc: String) {
    NOMBRE("Título", "A → Z", "Z → A"),
    FECHA("Fecha", "Más antiguo", "Más reciente"),
    TAMANO("Tamaño", "Más pequeño", "Más grande"),
    DURACION("Duración", "Más corto", "Más largo"),
    TIEMPO("Tiempo reproducido", "Menos", "Más"),
    ESTADO("Estado", "Nuevo primero", "Visto primero"),
    TIPO("Tipo", "A → Z", "Z → A"),
    RUTA("Ruta", "A → Z", "Z → A"),
    RESOLUCION("Resolución", "Menor", "Mayor"),
}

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

/**
 * Ordena por el criterio elegido; a igualdad (o sin dato), por nombre natural.
 * Lo que no se pasa (valor por omisión 0 / "") cuenta como "sin dato": esa lista cae al orden por nombre.
 */
fun <T> List<T>.ordenadoPor(
    o: Orden, nombre: (T) -> String, fecha: (T) -> Long, tamano: (T) -> Long, duracion: (T) -> Long,
    tiempo: (T) -> Long = { 0 }, estado: (T) -> Int = { 0 }, tipo: (T) -> String = { "" }, ruta: (T) -> String = { "" },
    resolucion: (T) -> Long = { 0 },
): List<T> {
    val porNombre = Comparator<T> { a, b -> compararNatural(nombre(a), nombre(b)) }
    val c: Comparator<T> = when (o.criterio) {
        Criterio.NOMBRE -> porNombre
        Criterio.FECHA -> compareBy(fecha).then(porNombre)
        Criterio.TAMANO -> compareBy(tamano).then(porNombre)
        Criterio.DURACION -> compareBy(duracion).then(porNombre)
        Criterio.TIEMPO -> compareBy(tiempo).then(porNombre)
        Criterio.ESTADO -> compareBy(estado).then(porNombre)
        Criterio.TIPO -> Comparator<T> { a, b -> tipo(a).lowercase().compareTo(tipo(b).lowercase()) }.then(porNombre)
        Criterio.RUTA -> Comparator<T> { a, b -> compararNatural(ruta(a), ruta(b)) }.then(porNombre)
        Criterio.RESOLUCION -> compareBy(resolucion).then(porNombre)
    }
    return sortedWith(if (o.descendente) c.reversed() else c)
}
