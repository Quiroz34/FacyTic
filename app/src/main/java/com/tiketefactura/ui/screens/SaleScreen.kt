package com.tiketefactura.ui.screens

import androidx.core.content.edit
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tiketefactura.data.BusinessRules
import com.tiketefactura.data.local.*
import com.tiketefactura.util.PdfGenerator
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.tiketefactura.util.Sharing

@Composable
internal fun BarcodePhoto(vm: MainViewModel, found: (String) -> Unit) {
    val context = LocalContext.current
    val options = remember { GmsBarcodeScannerOptions.Builder().enableAutoZoom().build() }
    val scanner = remember { GmsBarcodeScanning.getClient(context, options) }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
        scanner.startScan()
            .addOnSuccessListener { barcode -> barcode.rawValue?.let(found) ?: run { vm.error = "No se pudo leer el código" } }
            .addOnFailureListener { vm.error = "No se pudo abrir el escáner: ${it.message.orEmpty()}" }
    }) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text("Escanear código") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SaleScreen(vm: MainViewModel, products: List<Producto>, categories: List<Categoria>, clients: List<Cliente>, company: Empresa?, openProducts: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("quick-sale", android.content.Context.MODE_PRIVATE) }
    var showHint by remember { mutableStateOf(!preferences.getBoolean("sale_hint_seen", false)) }
    var quick by rememberSaveable { mutableStateOf(preferences.getBoolean("quick", true)) }
    var name by rememberSaveable { mutableStateOf("") }; var clientId by rememberSaveable { mutableStateOf<Int?>(null) }
    var method by rememberSaveable { mutableStateOf(preferences.getString("method", "EFECTIVO") ?: "EFECTIVO") }; var type by rememberSaveable { mutableStateOf(preferences.getString("type", "TICKET") ?: "TICKET") }
    var discount by rememberSaveable { mutableStateOf("0") }; var cash by rememberSaveable { mutableStateOf("") }
    var tax by rememberSaveable(company?.impuestoActivo) { mutableStateOf(company?.impuestoActivo ?: true) }
    var query by rememberSaveable { mutableStateOf("") }; var category by rememberSaveable { mutableStateOf("Todas") }
    var picker by remember { mutableStateOf(false) }; var signature by remember { mutableStateOf(false) }
    var requestSignature by rememberSaveable { mutableStateOf(false) }
    var quantity by remember { mutableStateOf<CartItem?>(null) }; var clear by remember { mutableStateOf(false) }
    val cart = vm.cart
    val savedSales by vm.db.cotizacionDao().getAll().collectAsState(initial = emptyList())
    val totalsResult = runCatching { BusinessRules.totals(cart.map { it.producto.precio to it.cantidad }, number(discount), if (tax) company?.impuestoPorcentaje ?: 16.0 else 0.0) }
    val totals = totalsResult.getOrNull()
    LaunchedEffect(quick, method, type) { preferences.edit { putBoolean("quick", quick).putString("method", method).putString("type", type) } }
    LaunchedEffect(quick) { if (quick && method == "CRÉDITO") method = "EFECTIVO" }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (showHint) item { Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Lightbulb, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) { Text("Tu primera venta", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold); Text("Agrega un concepto, elige cómo pagó el cliente y confirma. Usa Venta completa cuando necesites cliente, nota, crédito o descuento.", style = MaterialTheme.typography.bodySmall) }
                IconButton(onClick = { showHint = false; preferences.edit { putBoolean("sale_hint_seen", true) } }) { Icon(Icons.Default.Close, "Ocultar consejo") }
            }
        } }
        if (savedSales.any { it.estado == "ABIERTA" }) item { CardBlock("Cotizaciones y ventas pendientes") {
            savedSales.filter { it.estado == "ABIERTA" }.take(5).forEach { saved ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("${saved.numero} · ${saved.tipo.lowercase().replaceFirstChar { it.uppercase() }}", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text("${saved.clienteNombre} · ${money(saved.total)} · ${saved.fecha}", style = MaterialTheme.typography.bodySmall)
                    Row { TextButton(onClick = { vm.loadSavedSale(saved); name = saved.clienteNombre; clientId = saved.clienteId; discount = initial(saved.descuento); tax = saved.impuestoPorcentaje > 0; quick = false }) { Text("Cargar") }; TextButton(onClick = { Sharing.text(context, saved.numero, "${saved.tipo} ${saved.numero}\nCliente: ${saved.clienteNombre}\nTotal: ${money(saved.total)}\nFecha: ${saved.fecha}") }) { Text("Compartir") }; TextButton(onClick = { vm.action("Registro eliminado") { vm.db.cotizacionDao().delete(saved) } }) { Text("Eliminar") } }
                } }
            }
        } }
        item { CardBlock("Modo de venta") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (quick) Icons.Default.Bolt else Icons.Default.Tune, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column { Text(if (quick) "Venta rápida" else "Venta completa", style = MaterialTheme.typography.titleMedium); Text(if (cart.isEmpty()) "Carrito vacío" else "${cart.size} producto(s) seleccionado(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Choices(listOf("RÁPIDA", "COMPLETA"), if (quick) "RÁPIDA" else "COMPLETA") { quick = it == "RÁPIDA" }
            Text(if (quick) "Agrega productos y cobra. Se usará Consumidor final y tus preferencias guardadas." else "Permite cliente, nota de venta, crédito, descuento, impuesto y firma.", style = MaterialTheme.typography.bodySmall)
        } }
        if (!quick) item { CardBlock("1. Cliente y tipo de venta") {
            Input("Cliente", name, { name = it; clientId = null }); TextButton(onClick = { picker = true }) { Text("Seleccionar cliente registrado") }
            Choices(listOf("Ticket", "Nota de venta"), if (type == "TICKET") "Ticket" else "Nota de venta") { type = if (it == "Ticket") "TICKET" else "NOTA" }
            if (type != "TICKET") Text("La nota de venta es un comprobante comercial; no es un CFDI timbrado.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (method == "CRÉDITO" && clientId == null) Text("Selecciona un cliente registrado para crédito", color = MaterialTheme.colorScheme.error)
        } }
        item { CardBlock("2. Agregar productos o servicios") {
            if (products.isEmpty()) {
                Empty("Primero agrega al menos un producto o servicio al catálogo.", "Ir al catálogo", openProducts)
            }
            val favorites = products.filter { it.favorito }.take(12)
            if (favorites.isNotEmpty() && query.isBlank()) {
                Text("Favoritos", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    favorites.forEach { p -> AssistChip(onClick = { vm.add(p) }, label = { Text("${p.nombre} · ${money(p.precio)}") }, leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) }) }
                }
            }
            Input("Buscar nombre o código de barras", query, { query = it })
            BarcodePhoto(vm) { code -> val p = products.find { it.codigoBarras == code }; if (p == null) vm.message = "Código no registrado: $code" else { vm.add(p); query = "" } }
            Choices(listOf("Todas") + categories.map { it.nombre }, category) { category = it }
            val filtered = products.filter { (it.nombre.contains(query, true) || it.codigoBarras.orEmpty().contains(query, true)) && (category == "Todas" || categories.find { c -> c.id == it.categoriaId }?.nombre == category) }.take(20)
            if (filtered.isEmpty() && products.isNotEmpty()) Text("No encontramos productos o servicios con esos filtros. Prueba otra búsqueda.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            filtered.forEach { p -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                p.imagen?.let { encoded -> PdfGenerator.bitmap(encoded)?.let { bitmap -> androidx.compose.foundation.Image(bitmap.asImageBitmap(), null, Modifier.size(52.dp).padding(end = 8.dp), contentScale = ContentScale.Crop) } }
                Column(Modifier.weight(1f)) { Text(p.nombre); Text(if (p.tipo == com.tiketefactura.data.BusinessRepository.TYPE_SERVICE) "Servicio · ${money(p.precio)}" else "${money(p.precio)} por ${unitName(p.unidad)} · disponibles ${formatQuantity(p.stock, p.unidad)}", style = MaterialTheme.typography.bodySmall) }
                IconButton(onClick = { vm.add(p) }, enabled = !vm.busy) { Icon(Icons.Default.AddCircle, "Agregar ${p.nombre}") }
            } }
            if (products.size > 20 && query.isBlank()) Text("Busca para encontrar más productos", style = MaterialTheme.typography.bodySmall)
        } }
        item { Text("Conceptos seleccionados", style = MaterialTheme.typography.titleLarge) }
        if (cart.isEmpty()) item { Empty("Agrega un producto o servicio para empezar la venta") }
        items(cart, key = { it.producto.id }) { item -> CardBlock(item.producto.nombre) {
            Text("${formatQuantity(item.cantidad, item.producto.unidad)} × ${money(item.producto.precio)} = ${money(BusinessRules.lineTotal(item.producto.precio, item.cantidad))}")
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.quantity(item.producto, (item.cantidad - if (item.producto.unidad == "PZA") 1.0 else 0.1).coerceAtLeast(0.0)) }) { Icon(Icons.Default.Remove, "Restar") }
                TextButton(onClick = { quantity = item }) { Text("Cantidad: ${formatQuantity(item.cantidad, item.producto.unidad)}") }
                IconButton(onClick = { vm.add(item.producto) }) { Icon(Icons.Default.Add, "Sumar") }
                IconButton(onClick = { vm.quantity(item.producto, 0.0) }) { Icon(Icons.Default.Delete, "Quitar") }
            }
        } }
        item { CardBlock("3. Revisar y cobrar") {
            Text("Forma de pago", style = MaterialTheme.typography.labelLarge); Choices(if (quick) methods.filterNot { it == "CRÉDITO" } else methods, method) { method = it }
            if (!quick) {
                Input("Descuento en importe", discount, { discount = it }, true)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Impuesto ${company?.impuestoPorcentaje ?: 16.0}%", Modifier.weight(1f)); Switch(tax, { tax = it }) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Solicitar firma del cliente", Modifier.weight(1f)); Switch(requestSignature, { requestSignature = it }) }
            }
            totals?.let { Text("Subtotal: ${money(it.subtotal)}"); Text("Descuento: ${money(it.discount)}"); Text("Impuesto: ${money(it.tax)}"); Text("Total: ${money(it.total)}", style = MaterialTheme.typography.headlineSmall) }
            if (cart.isNotEmpty() && totals == null) Text(totalsResult.exceptionOrNull()?.message ?: "Revisa los importes", color = MaterialTheme.colorScheme.error)
            if (method == "EFECTIVO") {
                val cashValue = cash.trim().replace(',', '.').toDoubleOrNull()
                val cashInsufficient = cash.isNotBlank() && totals != null && (cashValue == null || cashValue < totals.total)
                Input("Efectivo recibido", cash, { cash = it }, true, isError = cashInsufficient, supportingText = if (cashInsufficient) "El importe debe cubrir el total de la venta." else null)
                totals?.let { calculated ->
                    val suggestions = listOf(calculated.total, kotlin.math.ceil(calculated.total / 50.0) * 50.0, kotlin.math.ceil(calculated.total / 100.0) * 100.0, 500.0, 1000.0).filter { it >= calculated.total }.distinct().take(4)
                    Text("Importe rápido", style = MaterialTheme.typography.labelMedium)
                    Choices(suggestions.map(::money), cash.toDoubleOrNull()?.let(::money).orEmpty()) { selected -> cash = selected.replace("$", "").replace(",", "") }
                }
                val change = runCatching { number(cash) - (totals?.total ?: 0.0) }.getOrDefault(0.0); Text("Cambio: ${money(change.coerceAtLeast(0.0))}", style = MaterialTheme.typography.titleLarge)
            }
            val cashReady = method != "EFECTIVO" || runCatching { number(cash) >= (totals?.total ?: Double.MAX_VALUE) }.getOrDefault(false)
            Button(enabled = !vm.busy && cart.isNotEmpty() && totals != null && cashReady && (method != "CRÉDITO" || clientId != null), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = {
                try {
                    if (method == "EFECTIVO") require(number(cash) >= totals!!.total) { "El efectivo recibido no cubre el total" }
                    if (!quick && requestSignature) signature = true
                    else vm.sale(if (quick) "Consumidor final" else name, if (quick) null else clientId, if (quick) "TICKET" else type, method, if (quick) 0.0 else number(discount), tax, if (method == "EFECTIVO") number(cash) else 0.0, null) { name = ""; clientId = null; discount = "0"; cash = "" }
                } catch (e: Exception) { vm.error = e.message }
            }) { Icon(Icons.Default.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text(totals?.let { "Cobrar ${money(it.total)}" } ?: "Cobrar y generar comprobante") }
            if (!quick && cart.isNotEmpty() && totals != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.action("Venta pendiente guardada", after = { vm.clear() }) { vm.repository.saveQuote(cart.map { com.tiketefactura.data.SaleLine(it.producto.id, it.cantidad) }, name, clientId, number(discount), tax, "PENDIENTE") } }, modifier = Modifier.weight(1f)) { Text("Guardar pendiente") }
                OutlinedButton(onClick = { vm.action("Cotización guardada", after = { vm.clear() }) { vm.repository.saveQuote(cart.map { com.tiketefactura.data.SaleLine(it.producto.id, it.cantidad) }, name, clientId, number(discount), tax, "COTIZACIÓN") } }, modifier = Modifier.weight(1f)) { Text("Cotizar") }
            }
            TextButton(onClick = { clear = true }, enabled = cart.isNotEmpty()) { Text("Vaciar carrito") }
        } }
    }
    if (picker) SearchClientDialog(clients, { picker = false }) { c -> name = c.nombre; clientId = c.id; picker = false }
    quantity?.let { item -> FormDialog("Cantidad de ${item.producto.nombre}", listOf(Field("q", if (item.producto.unidad == "PZA") "Piezas (número entero)" else "${unitName(item.producto.unidad)} (admite decimales, por ejemplo 0.5)", initial(item.cantidad), true)), { quantity = null }) { values, close -> vm.quantity(item.producto, number(values.getValue("q"))); close() } }
    if (clear) Confirm("Vaciar carrito", "Se quitarán los productos de esta venta.", { clear = false }) { vm.clear(); clear = false }
    if (signature) SignatureDialog({ signature = false }) { signed ->
        vm.sale(name, clientId, type, method, number(discount), tax, if (method == "EFECTIVO") number(cash) else 0.0, signed) { name = ""; clientId = null; discount = "0"; cash = ""; signature = false }
    }
}
@Composable
private fun SearchClientDialog(clients: List<Cliente>, dismiss: () -> Unit, select: (Cliente) -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Seleccionar cliente") }, text = { Column {
        Input("Buscar cliente o teléfono", query, { query = it })
        LazyColumn(Modifier.heightIn(max = 380.dp)) { items(clients.filter { it.nombre.contains(query, true) || it.telefono.orEmpty().contains(query) }) { c -> TextButton(onClick = { select(c) }) { Text("${c.nombre} · saldo ${money(c.deuda)}") } } }
    } }, confirmButton = { TextButton(onClick = dismiss) { Text("Cerrar") } })
}
@Composable
private fun SignatureDialog(dismiss: () -> Unit, confirm: (String?) -> Unit) {
    var strokes by remember { mutableStateOf(listOf<List<androidx.compose.ui.geometry.Offset>>()) }
    var size by remember { mutableStateOf(androidx.compose.ui.geometry.Size(1f, 1f)) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Firma opcional") }, text = { Column {
        Text("Firma aquí o confirma sin firma")
        Canvas(Modifier.fillMaxWidth().height(180.dp).background(Color.White).border(1.dp, Color.Gray).pointerInput(Unit) {
            detectDragGestures(onDragStart = { point -> strokes = strokes + listOf(listOf(point)) }, onDrag = { change, _ -> change.consume(); strokes = strokes.dropLast(1) + listOf((strokes.lastOrNull() ?: emptyList()) + change.position) })
        }) { size = this.size; strokes.forEach { points -> val path = Path(); points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }; drawPath(path, Color.Black, style = Stroke(width = 4f)) } }
        TextButton(onClick = { strokes = emptyList() }) { Text("Limpiar") }
    } }, confirmButton = { TextButton(onClick = {
        val data = if (strokes.isEmpty()) null else {
            val bitmap = createBitmap(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
            val canvas = AndroidCanvas(bitmap); canvas.drawColor(AndroidColor.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK; style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
            strokes.forEach { points -> val path = AndroidPath(); points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }; canvas.drawPath(path, paint) }
            PdfGenerator.encode(bitmap).also { bitmap.recycle() }
        }; confirm(data)
    }) { Text("Guardar venta") } }, dismissButton = { TextButton(onClick = dismiss) { Text("Volver") } })
}
