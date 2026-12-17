package com.tiketefactura.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ProductCsvTest {
    @Test fun importsCommaAndSemicolonCatalogs() {
        val comma = ProductCsv.parse("nombre,precio,costo,stock,codigo,categoria,unidad,tipo\n\"Café, grande\",35,12,4,123,Bebidas,PZA,PRODUCTO")
        assertEquals("Café, grande", comma.single().name)
        assertEquals(35.0, comma.single().price, 0.001)
        assertEquals("123", comma.single().barcode)

        val semicolon = ProductCsv.parse("nombre;precio;costo;stock;unidad;tipo\nLeche;24,50;18,20;3;L;PRODUCTO")
        assertEquals(24.5, semicolon.single().price, 0.001)
        assertEquals("L", semicolon.single().unit)
    }
}
