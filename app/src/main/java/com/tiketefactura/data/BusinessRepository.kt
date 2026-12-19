package com.tiketefactura.data

import androidx.room.withTransaction
import com.tiketefactura.data.local.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.json.JSONArray
import com.tiketefactura.util.ProductCsv
import javax.inject.Inject
import javax.inject.Singleton

data class SaleLine(val productId: Int, val quantity: Double)
data class PurchaseLine(val productId: Int, val quantity: Double, val cost: Double)

@Singleton
class BusinessRepository @Inject constructor(val db: AppDatabase) {
    private val rules = BusinessRules
    private fun positive(value: Double, label: String, zero: Boolean = false) {
        require(value.isFinite() && if (zero) value >= 0 else value > 0) { "$label inválido" }
    }

    suspend fun sale(lines: List<SaleLine>, clientName: String, clientId: Int?, type: String,
                     method: String, discount: Double, applyTax: Boolean, received: Double, signature: String?): DocumentoConItems = db.withTransaction {
        require(type in listOf("TICKET", "NOTA", "FACTURA") && method in METHODS) { "Tipo de venta inválido" }
        require(lines.map { it.productId }.distinct().size == lines.size) { "Hay productos repetidos" }
        val company = db.empresaDao().get().first() ?: Empresa()
        val products = db.productoDao().getAll().first().associateBy { it.id }
        val selected = lines.map { line ->
            val p = requireNotNull(products[line.productId]) { "El producto ya no existe" }
            positive(line.quantity, "Cantidad")
            require(p.unidad != UNIT_PIECE || line.quantity == kotlin.math.floor(line.quantity)) { "${p.nombre} se vende por pieza; usa cantidades completas" }
            require(p.tipo == TYPE_SERVICE || company.permitirSinStock || line.quantity <= p.stock) { "Stock insuficiente: ${p.nombre}" }
            p to line.quantity
        }
        val totals = rules.totals(selected.map { it.first.precio to it.second }, discount, if (applyTax) company.impuestoPorcentaje else 0.0)
        val client = db.clienteDao().getAll().first().find { it.id == clientId }
        require(clientId == null || client != null) { "El cliente ya no existe" }
        require(method != "CRÉDITO" || client != null) { "Selecciona un cliente registrado para vender a crédito" }
        if (method == "EFECTIVO") require(received.isFinite() && rules.amount(received) >= totals.total) { "El efectivo recibido no cubre el total" }
        val box = db.operacionesDao().cajaAbierta()
        val timestamp = rules.now()
        val snapshot = JSONObject().apply {
            put("nombre", company.nombre); put("ruc", company.ruc); put("direccion", company.direccion)
            put("telefono", company.telefono); put("eslogan", company.eslogan); put("mensajePie", company.mensajePie)
            put("logoUri", company.logoUri); put("formatoPapel", company.formatoPapel)
            put("mostrarContactoTicket", company.mostrarContactoTicket)
            put("telefonoEmergencia", company.telefonoEmergencia)
            put("mostrarEmergenciaTicket", company.mostrarEmergenciaTicket)
        }.toString()
        val id = db.documentoDao().insertDocumento(Documento(tipo = type, numero = "BORRADOR", fecha = timestamp,
            clienteNombre = client?.nombre ?: clientName.ifBlank { "Consumidor Final" }, clienteId = client?.id,
            subtotal = totals.subtotal, descuento = totals.discount, impuesto = totals.tax, total = totals.total,
            estado = if (method == "CRÉDITO" && totals.total > 0) "PENDIENTE" else "PAGADA", metodoPago = method,
            impuestoPorcentaje = if (applyTax) company.impuestoPorcentaje else 0.0, firma = signature,
            abonado = if (method == "CRÉDITO") 0.0 else totals.total, efectivoRecibido = if (method == "EFECTIVO") rules.amount(received) else 0.0,
            costoTotal = rules.amount(selected.sumOf { rules.lineTotal(it.first.costo, it.second) }), cajaId = box?.id, empresaSnapshot = snapshot)).toInt()
        val saved = requireNotNull(db.documentoDao().find(id)).documento.copy(numero = "${if (type == "TICKET") "T" else "N"}-${id.toString().padStart(8, '0')}")
        db.documentoDao().update(saved)
        db.documentoDao().insertItems(selected.map { (p, qty) -> DocumentoItem(documentoId = id, nombre = p.nombre,
            cantidad = qty, precio = p.precio, subtotal = rules.lineTotal(p.precio, qty), productoId = p.id, costo = p.costo, unidad = p.unidad) })
        selected.filter { (p, _) -> p.tipo != TYPE_SERVICE }.forEach { (p, qty) ->
            db.productoDao().update(p.copy(stock = rules.quantity(p.stock - qty)))
            db.inventarioDao().insert(InventarioMovimiento(productoId = p.id, productoNombre = p.nombre, cantidad = -qty, tipo = "VENTA ${saved.numero}", fecha = timestamp))
        }
        if (method == "CRÉDITO" && client != null) db.clienteDao().update(client.copy(deuda = rules.amount(client.deuda + totals.total)))
        requireNotNull(db.documentoDao().find(id))
    }

    suspend fun product(p: Producto) = db.withTransaction {
        require(p.nombre.isNotBlank()) { "Escribe el nombre del producto o servicio" }
        require(p.tipo in TYPES) { "Selecciona si es producto o servicio" }
        require(p.unidad in UNITS) { "Selecciona una unidad de venta válida" }
        positive(p.precio, "Precio", true); positive(p.costo, "Costo", true); positive(p.stockMinimo, "Stock mínimo", true)
        require(p.stock.isFinite()) { "Stock inválido" }
        val all = db.productoDao().getAll().first()
        require(all.none { it.id != p.id && rules.key(it.nombre) == rules.key(p.nombre) }) { "Ya existe un producto con ese nombre; distingue la presentación o variante" }
        val barcode = p.codigoBarras?.trim()?.ifBlank { null }
        require(barcode == null || all.none { it.id != p.id && it.codigoBarras?.trim() == barcode }) { "El código de barras ya está registrado" }
        require(p.unidad != UNIT_PIECE || p.stock == kotlin.math.floor(p.stock)) { "El stock de piezas debe ser un número entero" }
        require(p.unidad != UNIT_PIECE || p.stockMinimo == kotlin.math.floor(p.stockMinimo)) { "El stock mínimo de piezas debe ser un número entero" }
        val cleaned = p.copy(nombre = p.nombre.trim(), codigoBarras = barcode, proveedor = p.proveedor.trim(), precio = rules.amount(p.precio), costo = rules.amount(p.costo), stock = if (p.tipo == TYPE_SERVICE) 0.0 else p.stock, stockMinimo = if (p.tipo == TYPE_SERVICE) 0.0 else p.stockMinimo)
        if (p.id == 0) {
            require(p.stock >= 0) { "El stock inicial no puede ser negativo" }
            db.productoDao().insert(cleaned)
            val added = db.productoDao().getAll().first().maxBy { it.id }
            if (added.tipo != TYPE_SERVICE && added.stock != 0.0) movement(added, added.stock, "ENTRADA INICIAL")
        } else {
            val old = requireNotNull(all.find { it.id == p.id }) { "Producto inexistente" }
            // Stock is changed through the inventory screen, using a fresh value inside the transaction.
            db.productoDao().update(cleaned.copy(stock = if (cleaned.tipo == TYPE_SERVICE) 0.0 else old.stock))
        }
    }

    suspend fun importProducts(csv: String): Int = db.withTransaction {
        val rows = ProductCsv.parse(csv)
        val products = db.productoDao().getAll().first().toMutableList()
        val categories = db.categoriaDao().getAll().first().toMutableList()
        rows.forEach { row ->
            require(products.none { rules.key(it.nombre) == rules.key(row.name) }) { "Ya existe ${row.name}" }
            require(row.barcode == null || products.none { it.codigoBarras == row.barcode }) { "El código ${row.barcode} ya está registrado" }
            val categoryId = row.category?.let { categoryName ->
                categories.find { rules.key(it.nombre) == rules.key(categoryName) }?.id ?: run {
                    db.categoriaDao().insert(Categoria(nombre = categoryName.trim()))
                    db.categoriaDao().getAll().first().maxBy { it.id }.also(categories::add).id
                }
            }
            val product = Producto(nombre = row.name.trim(), precio = rules.amount(row.price), costo = rules.amount(row.cost), stock = row.stock,
                stockMinimo = row.minimum, codigoBarras = row.barcode, categoriaId = categoryId, proveedor = row.supplier,
                unidad = row.unit, tipo = row.type)
            db.productoDao().insert(product); products += db.productoDao().getAll().first().maxBy { it.id }
            if (product.tipo != TYPE_SERVICE && product.stock > 0) movement(products.last(), product.stock, "IMPORTACIÓN CSV")
        }
        rows.size
    }

    private suspend fun movement(p: Producto, qty: Double, type: String) {
        db.inventarioDao().insert(InventarioMovimiento(productoId = p.id, productoNombre = p.nombre, cantidad = qty, tipo = type, fecha = rules.now()))
    }

    suspend fun adjust(productId: Int, quantity: Double, reason: String) = db.withTransaction {
        require(quantity.isFinite() && quantity != 0.0 && reason.isNotBlank()) { "Indica cantidad y motivo del movimiento" }
        val p = requireNotNull(db.productoDao().getAll().first().find { it.id == productId }) { "Producto inexistente" }
        require(p.tipo != TYPE_SERVICE) { "Los servicios no manejan inventario" }
        require(p.unidad != UNIT_PIECE || quantity == kotlin.math.floor(quantity)) { "${p.nombre} se controla por piezas completas" }
        val nextStock = rules.quantity(p.stock + quantity)
        require(nextStock >= 0) { "El movimiento dejaría inventario negativo" }
        db.productoDao().update(p.copy(stock = nextStock))
        movement(p, quantity, "${if (quantity > 0) "ENTRADA" else "AJUSTE"}: $reason")
    }

    suspend fun client(c: Cliente) = db.withTransaction {
        rules.validateClient(c.nombre, c.telefono, c.correo)
        val all = db.clienteDao().getAll().first()
        val phone = rules.phoneKey(c.telefono); val email = rules.key(c.correo.orEmpty())
        require(all.none { it.id != c.id && (
            rules.key(it.nombre) == rules.key(c.nombre) && rules.phoneKey(it.telefono) == phone ||
            phone.isNotBlank() && rules.phoneKey(it.telefono) == phone || email.isNotBlank() && rules.key(it.correo.orEmpty()) == email)
        }) { "Ya existe un cliente con ese nombre y teléfono, teléfono o correo" }
        val cleaned = c.copy(nombre = c.nombre.trim(), telefono = c.telefono?.trim()?.ifBlank { null }, correo = c.correo?.trim()?.ifBlank { null }, direccion = c.direccion?.trim()?.ifBlank { null })
        if (c.id == 0) db.clienteDao().insert(cleaned.copy(deuda = 0.0)) else {
            val old = requireNotNull(all.find { it.id == c.id }) { "Cliente inexistente" }
            db.clienteDao().update(cleaned.copy(deuda = old.deuda))
        }
    }

    suspend fun category(c: Categoria) = db.withTransaction {
        require(c.nombre.isNotBlank()) { "Escribe el nombre de la categoría" }
        val all = db.categoriaDao().getAll().first()
        require(all.none { it.id != c.id && rules.key(it.nombre) == rules.key(c.nombre) }) { "La categoría ya existe" }
        if (c.id == 0) db.categoriaDao().insert(c.copy(nombre = c.nombre.trim())) else {
            require(all.any { it.id == c.id }) { "La categoría ya no existe" }
            db.categoriaDao().update(c.copy(nombre = c.nombre.trim()))
        }
    }

    suspend fun payment(clientId: Int, amount: Double, method: String, documentId: Int? = null): List<Abono> = db.withTransaction {
        require(method in METHODS && method != "CRÉDITO") { "Método de pago inválido" }
        val client = requireNotNull(db.clienteDao().getAll().first().find { it.id == clientId }) { "Cliente inexistente" }
        val balance = rules.payment(client.deuda, amount)
        var remaining = rules.amount(amount)
        val pending = db.documentoDao().getAllWithItems().first().map { it.documento }
            .filter { it.clienteId == clientId && it.estado != "ANULADA" && it.metodoPago == "CRÉDITO" && it.total > it.abonado }
            .sortedBy { it.id }
        val records = mutableListOf<Abono>()
        val box = db.operacionesDao().cajaAbierta()
        suspend fun record(docId: Int?, value: Double) {
            val a = Abono(clienteId = clientId, documentoId = docId, monto = value, fecha = rules.now(), metodo = method, cajaId = box?.id)
            records += a.copy(id = db.operacionesDao().insertAbono(a).toInt())
        }
        val targets = if (documentId != null) pending.filter { it.id == documentId } else pending
        if (documentId != null) require(targets.size == 1 && remaining <= rules.amount(targets.first().total - targets.first().abonado)) { "El abono supera el saldo del comprobante" }
        for (d in targets) {
            if (remaining <= 0) break
            val applied = minOf(remaining, rules.amount(d.total - d.abonado))
            val paid = rules.amount(d.abonado + applied)
            db.documentoDao().update(d.copy(abonado = paid, estado = if (paid >= d.total) "PAGADA" else "PENDIENTE"))
            record(d.id, applied); remaining = rules.amount(remaining - applied)
        }
        // A legacy balance can exist without matching documents. Its receipt remains explicit.
        if (remaining > 0) record(null, remaining)
        db.clienteDao().update(client.copy(deuda = balance))
        records
    }

    suspend fun cancel(id: Int, reason: String) = db.withTransaction {
        require(reason.isNotBlank()) { "Escribe el motivo de cancelación o devolución" }
        val full = requireNotNull(db.documentoDao().find(id)) { "Venta inexistente" }
        val d = full.documento
        require(d.estado != "ANULADA") { "La venta ya fue anulada" }
        require(d.estado != "DEVUELTA_PARCIAL") { "Completa la devolución desde Devolver productos para no duplicar existencias" }
        require(full.items.all { it.productoId != null }) { "Esta venta antigua no identifica los productos; requiere conciliación manual" }
        val box = db.operacionesDao().cajaAbierta()
        val refunds = if (d.metodoPago == "CRÉDITO") {
            val records = db.operacionesDao().abonos().first().filter { it.documentoId == d.id }
            require(rules.amount(records.sumOf { it.monto }) == rules.amount(d.abonado)) { "Hay abonos antiguos sin método conocido; concilia ese saldo antes de devolver" }
            records.groupBy { it.metodo }.mapValues { rules.amount(it.value.sumOf { a -> a.monto }) }
        } else mapOf(d.metodoPago to d.total)
        require(refunds["EFECTIVO"].let { it == null || it == 0.0 || box != null }) { "Abre una caja para registrar el reembolso en efectivo" }
        val products = db.productoDao().getAll().first().associateBy { it.id }
        full.items.forEach { item ->
            val p = requireNotNull(products[item.productoId]) { "No se puede restituir un producto eliminado" }
            if (p.tipo != TYPE_SERVICE) {
                db.productoDao().update(p.copy(stock = rules.quantity(p.stock + item.cantidad))); movement(p, item.cantidad, "DEVOLUCIÓN ${d.numero}: $reason")
            }
        }
        if (d.metodoPago == "CRÉDITO") {
            val c = requireNotNull(db.clienteDao().getAll().first().find { it.id == d.clienteId }) { "Cliente inexistente" }
            db.clienteDao().update(c.copy(deuda = rules.amount((c.deuda - (d.total - d.abonado)).coerceAtLeast(0.0))))
        }
        refunds.filterValues { it > 0 }.forEach { (method, value) ->
            db.operacionesDao().insertReembolso(Reembolso(documentoId = d.id, monto = value, metodo = method, fecha = rules.now(), cajaId = box?.id, motivo = reason))
        }
        db.documentoDao().update(d.copy(estado = "ANULADA", motivoAnulacion = reason))
    }

    suspend fun partialRefund(id: Int, quantities: Map<Int, Double>, reason: String) = db.withTransaction {
        require(reason.isNotBlank()) { "Escribe el motivo de la devolución" }
        val full = requireNotNull(db.documentoDao().find(id)) { "Venta inexistente" }
        val d = full.documento
        require(d.estado != "ANULADA") { "La venta ya fue anulada" }
        val previousItems = db.operacionesDao().devolucionItems().first().filter { returned -> full.items.any { it.id == returned.documentoItemId } }
        val selected = full.items.mapNotNull { item ->
            val quantity = quantities[item.id] ?: 0.0
            if (quantity <= 0) null else {
                require(quantity.isFinite()) { "Cantidad inválida" }
                val returned = previousItems.filter { it.documentoItemId == item.id }.sumOf { it.cantidad }
                require(quantity <= item.cantidad - returned + 0.000001) { "La devolución de ${item.nombre} supera lo disponible" }
                item to quantity
            }
        }
        require(selected.isNotEmpty()) { "Indica al menos una cantidad a devolver" }
        val selectedSubtotal = selected.sumOf { (item, quantity) -> item.subtotal / item.cantidad * quantity }
        val refundTotal = rules.amount(if (d.subtotal > 0) d.total * selectedSubtotal / d.subtotal else selectedSubtotal)
        require(refundTotal > 0) { "El reembolso debe ser mayor que cero" }
        val box = db.operacionesDao().cajaAbierta()
        val refunds = linkedMapOf<String, Double>()
        if (d.metodoPago != "CRÉDITO") refunds[d.metodoPago] = refundTotal else {
            val previousRefunds = db.operacionesDao().reembolsos().first().filter { it.documentoId == d.id }
            val originalOutstanding = rules.amount(d.total - d.abonado)
            val remainingOutstanding = rules.amount((originalOutstanding - previousRefunds.filter { it.metodo == "CRÉDITO" }.sumOf { it.monto }).coerceAtLeast(0.0))
            val creditReduction = minOf(refundTotal, remainingOutstanding)
            if (creditReduction > 0) refunds["CRÉDITO"] = creditReduction
            var paidToReturn = rules.amount(refundTotal - creditReduction)
            val paymentsByMethod = db.operacionesDao().abonos().first().filter { it.documentoId == d.id }.groupBy { it.metodo }
            for ((method, records) in paymentsByMethod) {
                if (paidToReturn <= 0) break
                val alreadyReturned = previousRefunds.filter { it.metodo == method }.sumOf { it.monto }
                val available = rules.amount((records.sumOf { it.monto } - alreadyReturned).coerceAtLeast(0.0))
                val value = minOf(available, paidToReturn)
                if (value > 0) { refunds[method] = rules.amount((refunds[method] ?: 0.0) + value); paidToReturn = rules.amount(paidToReturn - value) }
            }
            require(paidToReturn == 0.0) { "No se pudo conciliar el método de los abonos para este reembolso" }
            if (creditReduction > 0) {
                val client = requireNotNull(db.clienteDao().getAll().first().find { it.id == d.clienteId }) { "Cliente inexistente" }
                db.clienteDao().update(client.copy(deuda = rules.amount((client.deuda - creditReduction).coerceAtLeast(0.0))))
            }
        }
        require((refunds["EFECTIVO"] ?: 0.0) == 0.0 || box != null) { "Abre una caja para entregar el reembolso en efectivo" }
        val productMap = db.productoDao().getAll().first().associateBy { it.id }.toMutableMap()
        selected.forEach { (item, quantity) -> item.productoId?.let { productId ->
            val product = requireNotNull(productMap[productId]) { "No se puede restituir un producto eliminado" }
            if (product.tipo != TYPE_SERVICE) {
                val updated = product.copy(stock = rules.quantity(product.stock + quantity)); db.productoDao().update(updated); productMap[productId] = updated
                movement(product, quantity, "DEVOLUCIÓN PARCIAL ${d.numero}: $reason")
            }
        } }
        var primaryRefundId = 0
        refunds.filterValues { it > 0 }.forEach { (method, value) ->
            val refundId = db.operacionesDao().insertReembolso(Reembolso(documentoId = d.id, monto = value, metodo = method, fecha = rules.now(), cajaId = if (method == "CRÉDITO") null else box?.id, motivo = reason)).toInt()
            if (primaryRefundId == 0) primaryRefundId = refundId
        }
        db.operacionesDao().insertDevolucionItems(selected.map { (item, quantity) -> DevolucionItem(
            reembolsoId = primaryRefundId, documentoItemId = item.id, productoId = item.productoId, productoNombre = item.nombre,
            cantidad = quantity, subtotal = rules.amount(item.subtotal / item.cantidad * quantity)) })
        val totalReturned = rules.amount(db.operacionesDao().reembolsos().first().filter { it.documentoId == d.id }.sumOf { it.monto })
        db.documentoDao().update(d.copy(estado = if (totalReturned >= d.total) "ANULADA" else "DEVUELTA_PARCIAL", motivoAnulacion = reason))
    }

    suspend fun supplier(value: Proveedor) = db.withTransaction {
        require(value.nombre.isNotBlank()) { "Escribe el nombre del proveedor" }
        val all = db.proveedorDao().getAll().first()
        require(all.none { it.id != value.id && rules.key(it.nombre) == rules.key(value.nombre) }) { "Ese proveedor ya existe" }
        val cleaned = value.copy(nombre = value.nombre.trim(), telefono = value.telefono?.trim()?.ifBlank { null }, correo = value.correo?.trim()?.ifBlank { null }, notas = value.notas?.trim()?.ifBlank { null })
        if (value.id == 0) db.proveedorDao().insert(cleaned) else db.proveedorDao().update(cleaned)
    }

    suspend fun deleteSupplier(value: Proveedor) = db.withTransaction {
        require(db.compraDao().getAll().first().none { it.compra.proveedorId == value.id }) { "El proveedor tiene compras registradas" }
        db.proveedorDao().delete(value)
    }

    suspend fun purchase(supplierId: Int?, supplierName: String, lines: List<PurchaseLine>, method: String, notes: String) = db.withTransaction {
        require(supplierName.isNotBlank()) { "Selecciona o escribe el proveedor" }
        require(lines.isNotEmpty() && method in METHODS.filter { it != "CRÉDITO" }) { "Completa los datos de la compra" }
        val products = db.productoDao().getAll().first().associateBy { it.id }.toMutableMap()
        lines.forEach { line -> positive(line.quantity, "Cantidad"); positive(line.cost, "Costo", true); require(products[line.productId]?.tipo == TYPE_PRODUCT) { "Producto inválido" } }
        val total = rules.amount(lines.sumOf { rules.lineTotal(it.cost, it.quantity) })
        val box = db.operacionesDao().cajaAbierta()
        val expenseId = db.gastoDao().insert(Gasto(descripcion = "Compra a ${supplierName.trim()}", monto = total, fecha = rules.now(), categoria = "Mercancía", metodo = method, cajaId = box?.id)).toInt()
        val purchaseId = db.compraDao().insert(Compra(proveedorId = supplierId, proveedorNombre = supplierName.trim(), fecha = rules.now(), total = total, metodo = method, notas = notes.trim(), gastoId = expenseId)).toInt()
        val items = lines.map { line ->
            val product = requireNotNull(products[line.productId])
            val newStock = rules.quantity(product.stock + line.quantity)
            val weightedCost = if (newStock > 0) rules.amount((product.stock * product.costo + line.quantity * line.cost) / newStock) else line.cost
            val updated = product.copy(stock = newStock, costo = weightedCost, proveedor = supplierName.trim())
            db.productoDao().update(updated); products[line.productId] = updated
            movement(product, line.quantity, "COMPRA #$purchaseId: ${supplierName.trim()}")
            CompraItem(compraId = purchaseId, productoId = product.id, productoNombre = product.nombre, cantidad = line.quantity, costo = rules.amount(line.cost), subtotal = rules.lineTotal(line.cost, line.quantity))
        }
        db.compraDao().insertItems(items)
    }

    suspend fun saveQuote(lines: List<SaleLine>, clientName: String, clientId: Int?, discount: Double, tax: Boolean, type: String): Cotizacion = db.withTransaction {
        require(type in setOf("COTIZACIÓN", "PENDIENTE") && lines.isNotEmpty()) { "No hay productos para guardar" }
        val company = db.empresaDao().get().first() ?: Empresa()
        val products = db.productoDao().getAll().first().associateBy { it.id }
        val selected = lines.map { line -> requireNotNull(products[line.productId]) to line.quantity }
        val totals = rules.totals(selected.map { it.first.precio to it.second }, discount, if (tax) company.impuestoPorcentaje else 0.0)
        val items = JSONArray().apply { selected.forEach { (product, quantity) -> put(JSONObject().apply { put("productId", product.id); put("quantity", quantity) }) } }.toString()
        val draft = Cotizacion(numero = "BORRADOR", fecha = rules.now(), clienteNombre = clientName.ifBlank { "Consumidor final" }, clienteId = clientId,
            itemsJson = items, descuento = rules.amount(discount), impuestoPorcentaje = if (tax) company.impuestoPorcentaje else 0.0, total = totals.total, tipo = type)
        val id = db.cotizacionDao().insert(draft).toInt()
        draft.copy(id = id, numero = "${if (type == "COTIZACIÓN") "C" else "P"}-${id.toString().padStart(6, '0')}").also { db.cotizacionDao().update(it) }
    }

    suspend fun deleteProduct(p: Producto) = db.withTransaction {
        require(db.documentoDao().getAllWithItems().first().none { doc -> doc.items.any { it.productoId == p.id } }) { "El producto tiene ventas; conserva su historial" }
        db.productoDao().delete(p)
    }

    /** Carga un pequeño catálogo de ejemplo para practicar ventas al instante. */
    suspend fun loadSampleProducts(): Int = db.withTransaction {
        val existingCategories = db.categoriaDao().getAll().first().associateBy { rules.key(it.nombre) }.toMutableMap()
        suspend fun categoryId(name: String): Int {
            existingCategories[rules.key(name)]?.let { return it.id }
            db.categoriaDao().insert(Categoria(nombre = name))
            val created = db.categoriaDao().getAll().first().first { rules.key(it.nombre) == rules.key(name) }
            existingCategories[rules.key(name)] = created
            return created.id
        }
        val bebidas = categoryId("Bebidas")
        val alimentos = categoryId("Alimentos")
        val servicios = categoryId("Servicios")
        val existingNames = db.productoDao().getAll().first().map { rules.key(it.nombre) }.toMutableSet()
        val samples = listOf(
            Producto(nombre = "Café americano", precio = 35.0, costo = 10.0, stock = 30.0, stockMinimo = 5.0, categoriaId = bebidas, unidad = UNIT_PIECE, favorito = true, tipo = TYPE_PRODUCT, descripcion = SAMPLE_TAG),
            Producto(nombre = "Agua 600 ml", precio = 15.0, costo = 6.0, stock = 40.0, stockMinimo = 10.0, categoriaId = bebidas, unidad = UNIT_PIECE, favorito = true, tipo = TYPE_PRODUCT, descripcion = SAMPLE_TAG),
            Producto(nombre = "Refresco 355 ml", precio = 22.0, costo = 11.0, stock = 24.0, stockMinimo = 6.0, categoriaId = bebidas, unidad = UNIT_PIECE, favorito = false, tipo = TYPE_PRODUCT, descripcion = SAMPLE_TAG),
            Producto(nombre = "Empanada casera", precio = 28.0, costo = 12.0, stock = 18.0, stockMinimo = 4.0, categoriaId = alimentos, unidad = UNIT_PIECE, favorito = false, tipo = TYPE_PRODUCT, descripcion = SAMPLE_TAG),
            Producto(nombre = "Fruta a granel", precio = 48.0, costo = 25.0, stock = 12.0, stockMinimo = 3.0, categoriaId = alimentos, unidad = UNIT_KILOGRAM, favorito = false, tipo = TYPE_PRODUCT, descripcion = SAMPLE_TAG),
            Producto(nombre = "Envío a domicilio", precio = 30.0, costo = 0.0, stock = 0.0, stockMinimo = 0.0, categoriaId = servicios, unidad = UNIT_PIECE, favorito = false, tipo = TYPE_SERVICE, descripcion = SAMPLE_TAG)
        )
        var added = 0
        samples.forEach { sample ->
            if (existingNames.add(rules.key(sample.nombre))) {
                db.productoDao().insert(sample)
                added++
            }
        }
        added
    }

    /** Elimina los productos de ejemplo que aún no tienen ventas; los vendidos se conservan sin la marca de ejemplo. */
    suspend fun clearSampleProducts(): Pair<Int, Int> = db.withTransaction {
        val docs = db.documentoDao().getAllWithItems().first()
        val soldIds = docs.flatMap { it.items }.mapNotNull { it.productoId }.toSet()
        val samples = db.productoDao().getAll().first().filter { it.descripcion == SAMPLE_TAG }
        var deleted = 0
        var kept = 0
        samples.forEach { p ->
            if (p.id in soldIds) {
                db.productoDao().update(p.copy(descripcion = null))
                kept++
            } else {
                db.productoDao().delete(p)
                deleted++
            }
        }
        deleted to kept
    }
    suspend fun deleteClient(c: Cliente) = db.withTransaction {
        val fresh = requireNotNull(db.clienteDao().getAll().first().find { it.id == c.id })
        require(fresh.deuda == 0.0 && db.documentoDao().getAllWithItems().first().none { it.documento.clienteId == c.id } && db.operacionesDao().abonos().first().none { it.clienteId == c.id }) { "El cliente tiene deuda o historial; no se puede eliminar" }
        db.clienteDao().delete(fresh)
    }
    suspend fun expense(description: String, value: Double, category: String, method: String, id: Int = 0) = db.withTransaction {
        require(description.isNotBlank()) { "Escribe la descripción" }; positive(rules.amount(value), "Monto")
        require(method in METHODS && method != "CRÉDITO")
        if (id == 0) db.gastoDao().insert(Gasto(descripcion = description.trim(), monto = rules.amount(value), fecha = rules.now(), categoria = category, metodo = method, cajaId = db.operacionesDao().cajaAbierta()?.id))
        else {
            val old = requireNotNull(db.gastoDao().getAll().first().find { it.id == id }) { "El gasto ya no existe" }
            require(old.monto >= 0) { "Este registro es un abono antiguo; requiere conciliación" }
            require(old.cajaId == null || old.cajaId == db.operacionesDao().cajaAbierta()?.id) { "El gasto pertenece a una caja cerrada" }
            db.gastoDao().update(old.copy(descripcion = description.trim(), monto = rules.amount(value), categoria = category, metodo = method))
        }
    }
    suspend fun deleteExpense(g: Gasto) = db.withTransaction {
        require(g.monto >= 0) { "Este registro es un abono antiguo; requiere conciliación" }
        require(g.cajaId == null || g.cajaId == db.operacionesDao().cajaAbierta()?.id) { "El gasto pertenece a una caja cerrada" }
        db.gastoDao().delete(g)
    }
    suspend fun openBox(fund: Double) = db.withTransaction {
        positive(fund, "Fondo", true)
        require(db.operacionesDao().cajaAbierta() == null) { "Ya hay una caja abierta" }
        db.operacionesDao().insertCaja(Caja(apertura = rules.now(), fondo = rules.amount(fund)))
    }
    suspend fun closeBox(counted: Double) = db.withTransaction {
        positive(counted, "Efectivo contado", true)
        val c = requireNotNull(db.operacionesDao().cajaAbierta()) { "No hay caja abierta" }
        val expected = expectedCash(c, db.documentoDao().getAllWithItems().first(), db.operacionesDao().abonos().first(), db.gastoDao().getAll().first(), db.operacionesDao().reembolsos().first())
        db.operacionesDao().updateCaja(c.copy(cierre = rules.now(), contado = rules.amount(counted), esperado = expected))
    }
    suspend fun company(e: Empresa) {
        require(e.nombre.isNotBlank()) { "Escribe el nombre del negocio" }
        require(e.impuestoPorcentaje.isFinite() && e.impuestoPorcentaje in 0.0..100.0) { "Impuesto inválido" }
        require(e.formatoPapel in listOf("A4", "58", "80"))
        db.empresaDao().insert(e)
    }
    companion object {
        val METHODS = listOf("EFECTIVO", "TARJETA", "TRANSFERENCIA", "CRÉDITO")
        const val UNIT_PIECE = "PZA"
        const val UNIT_KILOGRAM = "KG"
        const val UNIT_LITER = "L"
        const val TYPE_PRODUCT = "PRODUCTO"
        const val TYPE_SERVICE = "SERVICIO"
        const val SAMPLE_TAG = "[EJEMPLO]"
        val TYPES = setOf(TYPE_PRODUCT, TYPE_SERVICE)
        val UNITS = setOf(UNIT_PIECE, UNIT_KILOGRAM, UNIT_LITER)
        fun expectedCash(c: Caja, docs: List<DocumentoConItems>, payments: List<Abono>, expenses: List<Gasto>, refunds: List<Reembolso> = emptyList()): Double = BusinessRules.amount(c.fondo +
            docs.filter { it.documento.cajaId == c.id && it.documento.metodoPago == "EFECTIVO" }.sumOf { it.documento.total } +
            payments.filter { it.cajaId == c.id && it.metodo == "EFECTIVO" }.sumOf { it.monto } -
            expenses.filter { it.cajaId == c.id && it.metodo == "EFECTIVO" && it.monto > 0 }.sumOf { it.monto } -
            refunds.filter { it.cajaId == c.id && it.metodo == "EFECTIVO" }.sumOf { it.monto })
    }
}
