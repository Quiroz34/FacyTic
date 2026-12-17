package com.tiketefactura.util

/** CSV sencillo con comillas, comas o punto y coma, pensado para catálogos de Excel. */
object ProductCsv {
    data class Row(
        val name: String,
        val price: Double,
        val cost: Double,
        val stock: Double,
        val minimum: Double,
        val barcode: String?,
        val category: String?,
        val supplier: String,
        val unit: String,
        val type: String
    )

    val template = "nombre,precio,costo,stock,stock_minimo,codigo,categoria,proveedor,unidad,tipo\n" +
        "Café americano,35,12,20,5,750000000001,Cafetería,Proveedor ejemplo,PZA,PRODUCTO\n"

    fun parse(text: String): List<Row> {
        require(text.length <= 5_000_000) { "El archivo supera 5 MB" }
        val lines = text.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.toList()
        require(lines.size >= 2) { "El CSV no contiene productos" }
        val delimiter = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
        val headers = split(lines.first(), delimiter).map(::header)
        fun index(vararg names: String) = headers.indexOfFirst { it in names }
        val nameIndex = index("nombre", "producto", "servicio")
        val priceIndex = index("precio", "precioventa", "venta")
        require(nameIndex >= 0 && priceIndex >= 0) { "El CSV necesita las columnas nombre y precio" }
        fun value(values: List<String>, vararg names: String): String {
            val i = index(*names); return if (i >= 0) values.getOrElse(i) { "" }.trim() else ""
        }
        fun number(raw: String, default: Double): Double = raw.trim().replace("$", "").replace(" ", "")
            .let { cleaned ->
                val normalized = if (delimiter == ';') cleaned.replace(',', '.') else cleaned.replace(",", "")
                normalized.toDoubleOrNull() ?: default
            }
        return lines.drop(1).mapIndexed { rowIndex, line ->
            val values = split(line, delimiter)
            val name = values.getOrElse(nameIndex) { "" }.trim()
            require(name.isNotBlank()) { "Fila ${rowIndex + 2}: falta el nombre" }
            val priceRaw = values.getOrElse(priceIndex) { "" }
            val price = number(priceRaw, Double.NaN)
            require(price.isFinite() && price >= 0) { "Fila ${rowIndex + 2}: precio inválido" }
            val type = value(values, "tipo").uppercase().let { if (it in setOf("SERVICIO", "SERVICE")) "SERVICIO" else "PRODUCTO" }
            val unit = value(values, "unidad").uppercase().let { if (it in setOf("KG", "L", "PZA")) it else "PZA" }
            val stock = if (type == "SERVICIO") 0.0 else number(value(values, "stock", "existencia"), 0.0)
            val minimum = if (type == "SERVICIO") 0.0 else number(value(values, "stockminimo", "minimo"), 5.0)
            require(stock >= 0 && minimum >= 0) { "Fila ${rowIndex + 2}: existencias inválidas" }
            Row(name, price, number(value(values, "costo", "costocompra"), 0.0), stock, minimum,
                value(values, "codigo", "codigobarras", "barcode").ifBlank { null }, value(values, "categoria").ifBlank { null },
                value(values, "proveedor"), unit, type)
        }
    }

    private fun header(value: String) = java.text.Normalizer.normalize(value.trim().lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]"), "")

    private fun split(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>(); val current = StringBuilder(); var quoted = false; var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { current.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == delimiter && !quoted -> { result += current.toString(); current.clear() }
                else -> current.append(c)
            }
            i++
        }
        require(!quoted) { "El CSV contiene comillas sin cerrar" }
        result += current.toString(); return result
    }
}
