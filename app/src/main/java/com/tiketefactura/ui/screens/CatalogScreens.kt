package com.tiketefactura.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiketefactura.data.local.*
import com.tiketefactura.data.BusinessRepository
import kotlinx.coroutines.flow.first
import com.tiketefactura.util.ProductCsv
import com.tiketefactura.util.Sharing
import com.tiketefactura.util.PdfGenerator
import java.io.File

@Composable
internal fun ProductsScreen(vm: MainViewModel, products: List<Producto>, categories: List<Categoria>) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }; var category by rememberSaveable { mutableStateOf("Todas") }; var type by rememberSaveable { mutableStateOf("TODOS") }
    var editing by remember { mutableStateOf<Producto?>(null) }; var deleting by remember { mutableStateOf<Producto?>(null) }; var manage by remember { mutableStateOf(false) }
    var clearingSamples by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val hasSamples = remember(products) { products.any { it.descripcion == BusinessRepository.SAMPLE_TAG } }
    val csvImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) {
        vm.action("Productos importados") {
            val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            vm.repository.importProducts(text)
        }
    } }
    val filtered = products.filter { (it.nombre.contains(query, true) || it.codigoBarras.orEmpty().contains(query, true)) && (category == "Todas" || categories.find { c -> c.id == it.categoriaId }?.nombre == category) && (type == "TODOS" || type == "PRODUCTOS" && it.tipo == BusinessRepository.TYPE_PRODUCT || type == "SERVICIOS" && it.tipo == BusinessRepository.TYPE_SERVICE) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Barra superior compacta (solo 1 fila fija para dejar el máximo espacio al scroll)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Input("Buscar producto o código", query, { query = it }, modifier = Modifier.weight(1f))
            FilledIconButton(
                onClick = { editing = Producto(nombre = "", precio = 0.0) },
                modifier = Modifier.size(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Icon(Icons.Default.Add, "Agregar producto o servicio") }
            Box {
                FilledTonalIconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Icon(Icons.Default.MoreVert, "Más opciones") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Categorías") },
                        leadingIcon = { Icon(Icons.Default.Category, null) },
                        onClick = { menuOpen = false; manage = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Importar CSV") },
                        leadingIcon = { Icon(Icons.Default.UploadFile, null) },
                        onClick = { menuOpen = false; csvImport.launch(arrayOf("text/csv", "text/plain", "application/vnd.ms-excel")) }
                    )
                    DropdownMenuItem(
                        text = { Text("Descargar plantilla CSV") },
                        leadingIcon = { Icon(Icons.Default.Download, null) },
                        onClick = {
                            menuOpen = false
                            val file = File(context.cacheDir, "Plantilla-productos.csv")
                            file.writeText(ProductCsv.template)
                            Sharing.file(context, file, "text/csv")
                        }
                    )
                }
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Choices(listOf("Todos", "Productos", "Servicios"), when (type) { "PRODUCTOS" -> "Productos"; "SERVICIOS" -> "Servicios"; else -> "Todos" }) { type = it.uppercase() }
                    if (categories.isNotEmpty()) {
                        Choices(listOf("Todas") + categories.map { it.nombre }, category) { category = it }
                    }
                }
            }
            if (hasSamples) item {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(8.dp))
                        Text("Productos de ejemplo activos", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        TextButton(onClick = { clearingSamples = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("Borrar") }
                    }
                }
            }
            if (filtered.isEmpty()) item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Empty(if (query.isBlank()) "Aún no tienes productos ni servicios. Crea el primero o carga ejemplos para practicar." else "No encontramos productos o servicios con esa búsqueda.", if (query.isBlank()) "Agregar primero" else null) { editing = Producto(nombre = "", precio = 0.0) }
                    if (query.isBlank() && products.isEmpty()) {
                        OutlinedButton(onClick = { vm.action("Productos de ejemplo cargados") { vm.repository.loadSampleProducts() } }) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Cargar productos de ejemplo")
                        }
                    }
                }
            }
            items(filtered, key = { it.id }) { p ->
                val isService = p.tipo == BusinessRepository.TYPE_SERVICE
                val lowStock = !isService && p.stock <= p.stockMinimo
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            p.imagen?.let { encoded ->
                                PdfGenerator.bitmap(encoded)?.let { bitmap ->
                                    androidx.compose.foundation.Image(
                                        bitmap.asImageBitmap(),
                                        "Imagen de ${p.nombre}",
                                        Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (p.favorito) {
                                        Icon(Icons.Default.Star, null, Modifier.size(15.dp).padding(end = 3.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                    Text(p.nombre, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(
                                    if (isService) "Servicio · Costo ${money(p.costo)}"
                                    else "Stock ${formatQuantity(p.stock, p.unidad)} · Costo ${money(p.costo)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (lowStock) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val extra = listOfNotNull(
                                    p.codigoBarras?.takeIf { it.isNotBlank() }?.let { "Cód: $it" },
                                    p.proveedor.takeIf { it.isNotBlank() }
                                ).joinToString(" · ")
                                if (extra.isNotBlank()) {
                                    Text(extra, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Text(money(p.precio), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { editing = p }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Editar", style = MaterialTheme.typography.labelMedium) }
                            TextButton(onClick = { editing = p.copy(id = 0, nombre = "${p.nombre} copia", codigoBarras = null, stock = 0.0) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Duplicar", style = MaterialTheme.typography.labelMedium) }
                            TextButton(onClick = { deleting = p }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Eliminar", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { p -> ProductEditor(vm, p, categories) { editing = null } }
    deleting?.let { p -> Confirm("Eliminar producto", "¿Eliminar ${p.nombre}? Los productos con ventas se conservan para proteger el historial.", { deleting = null }) { vm.action(after = { deleting = null }) { vm.repository.deleteProduct(p) } } }
    if (manage) CategoryDialog(vm, categories) { manage = false }
    if (clearingSamples) Confirm(
        "Borrar productos de ejemplo",
        "Se quitarán los productos de ejemplo que no tengan ventas. Si ya vendiste alguno, se conservará para proteger tu historial.",
        { clearingSamples = false }
    ) {
        vm.action("Productos de ejemplo eliminados", after = { clearingSamples = false }) { vm.repository.clearSampleProducts() }
    }
}
@Composable
private fun ProductEditor(vm: MainViewModel, p: Producto, categories: List<Categoria>, dismiss: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(p.nombre) }; var price by remember { mutableStateOf(initial(p.precio)) }
    var cost by remember { mutableStateOf(initial(p.costo)) }; var stock by remember { mutableStateOf(initial(p.stock)) }
    var minimum by remember { mutableStateOf(initial(p.stockMinimo)) }; var code by remember { mutableStateOf(p.codigoBarras.orEmpty()) }
    var supplier by remember { mutableStateOf(p.proveedor) }; var unit by remember { mutableStateOf(p.unidad) }; var cat by remember { mutableStateOf(p.categoriaId) }; var error by remember { mutableStateOf<String?>(null) }
    var favorite by remember { mutableStateOf(p.favorito) }
    var productType by remember { mutableStateOf(p.tipo) }
    var image by remember { mutableStateOf(p.imagen) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) {
        runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / 600).coerceAtLeast(1) }
            val bitmap = context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, options) } ?: error("No se pudo leer la imagen")
            image = PdfGenerator.encode(bitmap); bitmap.recycle()
        }.onFailure { error = it.message }
    } }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (p.id == 0) "Nuevo producto o servicio" else "Editar producto o servicio") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choices(listOf("PRODUCTO", "SERVICIO"), productType) { productType = it }
            image?.let { encoded -> PdfGenerator.bitmap(encoded)?.let { bitmap -> androidx.compose.foundation.Image(bitmap.asImageBitmap(), "Imagen de $name", Modifier.fillMaxWidth().height(150.dp), contentScale = ContentScale.Fit) } }
            Row { TextButton(onClick = { imagePicker.launch("image/*") }) { Text(if (image == null) "Agregar imagen" else "Cambiar imagen") }; if (image != null) TextButton(onClick = { image = null }) { Text("Quitar") } }
            Input("Nombre", name, { name = it }); Input("Precio de venta", price, { price = it }, true); Input(if (productType == "SERVICIO") "Costo del servicio" else "Costo de compra", cost, { cost = it }, true)
            if (productType == "PRODUCTO") {
                if (p.id == 0) Input("Stock inicial", stock, { stock = it }, true) else Text("Stock actual: ${p.stock}. Modifícalo en Inventario.")
                Choices(listOf("PZA", "KG", "L"), unit) { unit = it }
                Text("Unidad: ${unitName(unit)}. Kilogramos y litros aceptan decimales, por ejemplo 0.5.", style = MaterialTheme.typography.bodySmall)
                Input("Stock mínimo", minimum, { minimum = it }, true); Input("Código de barras", code, { code = it }); BarcodePhoto(vm) { code = it }
                Input("Proveedor", supplier, { supplier = it })
            } else Text("Los servicios se venden sin controlar existencias.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Mostrar en venta rápida", Modifier.weight(1f)); Switch(favorite, { favorite = it }) }
            Choices(listOf("Sin categoría") + categories.map { it.nombre }, categories.find { it.id == cat }?.nombre ?: "Sin categoría") { selected -> cat = categories.find { it.nombre == selected }?.id }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(onClick = { try {
        val value = p.copy(nombre = name.trim(), precio = number(price), costo = number(cost), stock = if (productType == "SERVICIO") 0.0 else number(stock), stockMinimo = if (productType == "SERVICIO") 0.0 else number(minimum), codigoBarras = if (productType == "SERVICIO") null else code.trim().ifBlank { null }, proveedor = if (productType == "SERVICIO") "" else supplier.trim(), categoriaId = cat, unidad = unit, favorito = favorite, tipo = productType, imagen = image)
        vm.action(after = dismiss) { vm.repository.product(value) }
    } catch (e: Exception) { error = e.message } }) { Text("Guardar") } }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } })
}
@Composable
private fun CategoryDialog(vm: MainViewModel, categories: List<Categoria>, dismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }; var selected by remember { mutableStateOf<Categoria?>(null) }; var deleting by remember { mutableStateOf<Categoria?>(null) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Categorías") }, text = { Column {
        Input("Nombre", name, { name = it })
        Button(onClick = { val value = name.trim(); val current = selected; vm.action(after = { name = ""; selected = null }) {
            vm.repository.category((current ?: Categoria(nombre = value)).copy(nombre = value))
        } }) { Text(if (selected == null) "Agregar" else "Guardar cambios") }
        LazyColumn(Modifier.heightIn(max = 320.dp)) { items(categories) { c -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.nombre, Modifier.weight(1f)); IconButton(onClick = { selected = c; name = c.nombre }) { Icon(Icons.Default.Edit, "Editar") }; IconButton(onClick = { deleting = c }) { Icon(Icons.Default.Delete, "Eliminar") }
        } } }
    } }, confirmButton = { TextButton(onClick = dismiss) { Text("Cerrar") } })
    deleting?.let { c -> Confirm("Eliminar categoría", "Los productos de ${c.nombre} quedarán sin categoría.", { deleting = null }) { vm.action(after = { deleting = null }) { vm.db.categoriaDao().delete(c) } } }
}

@Composable
internal fun InventoryScreen(vm: MainViewModel, products: List<Producto>, movements: List<InventarioMovimiento>) {
    var query by rememberSaveable { mutableStateOf("") }; var product by remember { mutableStateOf<Producto?>(null) }; var filter by rememberSaveable { mutableStateOf("Todos") }
    val suppliers by vm.db.proveedorDao().getAll().collectAsState(initial = emptyList())
    val purchases by vm.db.compraDao().getAll().collectAsState(initial = emptyList())
    var newPurchase by remember { mutableStateOf(false) }; var manageSuppliers by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(if (filter == "Compras") "Buscar compra o proveedor" else "Buscar producto", query, { query = it })
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Choices(listOf("Todos", "Stock bajo", "Movimientos", "Compras"), filter) { filter = it } }
            if (filter == "Compras") item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { newPurchase = true }, modifier = Modifier.weight(1f)) { Text("Registrar compra") }
                    OutlinedButton(onClick = { manageSuppliers = true }, modifier = Modifier.weight(1f)) { Text("Proveedores") }
                }
            }
            if (filter == "Compras") {
                if (purchases.isEmpty()) item { Empty("Aún no hay compras registradas", "Registrar primera compra") { newPurchase = true } }
                items(purchases.filter { it.compra.proveedorNombre.contains(query, true) || it.compra.id.toString().contains(query) }, key = { "purchase-${it.compra.id}" }) { purchase ->
                    Card(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Compra #${purchase.compra.id} · ${purchase.compra.proveedorNombre}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(money(purchase.compra.total), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                            Text("${purchase.compra.fecha} · ${purchase.compra.metodo}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            purchase.items.forEach { Text("${formatQuantity(it.cantidad, products.find { p -> p.id == it.productoId }?.unidad ?: "PZA")} × ${it.productoNombre} · ${money(it.subtotal)}", style = MaterialTheme.typography.bodySmall) }
                            if (purchase.compra.notas.isNotBlank()) Text(purchase.compra.notas, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else if (filter != "Movimientos") {
                val list = products.filter { it.tipo != BusinessRepository.TYPE_SERVICE && it.nombre.contains(query, true) && (filter != "Stock bajo" || it.stock <= it.stockMinimo) }
                if (list.isEmpty()) item { Empty(if (filter == "Stock bajo") "Todo tu inventario está arriba del mínimo" else "No encontramos productos") }
                items(list, key = { it.id }) { p ->
                    val low = p.stock <= p.stockMinimo
                    Card(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(p.nombre, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "Stock: ${formatQuantity(p.stock, p.unidad)} (mín. ${formatQuantity(p.stockMinimo, p.unidad)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (low) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text("Costo: ${money(p.costo)} · ${p.proveedor.ifBlank { "Sin proveedor" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            FilledTonalButton(
                                onClick = { product = p },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Ajustar", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
            } else {
                if (movements.isEmpty()) item { Empty("Sin movimientos de inventario") }
                items(movements.filter { it.productoNombre.contains(query, true) }, key = { it.id }) { m ->
                    Card(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.productoNombre, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${m.tipo} · ${m.fecha}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                "${if (m.cantidad > 0) "+" else ""}${m.cantidad}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (m.cantidad >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
    product?.let { p -> FormDialog("Movimiento: ${p.nombre}", listOf(Field("q", "${unitName(p.unidad)}: positiva entra, negativa sale${if (p.unidad == "PZA") " (entero)" else " (admite decimales)"}", "", true), Field("r", "Motivo / referencia de compra")), { product = null }) { v, close ->
        val qty = number(v.getValue("q")); vm.action(after = close) { vm.repository.adjust(p.id, qty, v.getValue("r")) }
    } }
    if (newPurchase) PurchaseDialog(vm, products.filter { it.tipo == BusinessRepository.TYPE_PRODUCT }, suppliers) { newPurchase = false }
    if (manageSuppliers) SuppliersDialog(vm, suppliers) { manageSuppliers = false }
}

private data class PurchaseDraftLine(val product: Producto, val quantity: Double, val cost: Double)

@Composable
private fun PurchaseDialog(vm: MainViewModel, products: List<Producto>, suppliers: List<Proveedor>, dismiss: () -> Unit) {
    var supplierId by remember { mutableStateOf<Int?>(null) }; var supplierName by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("EFECTIVO") }; var notes by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }; var selected by remember { mutableStateOf<Producto?>(null) }
    var quantity by remember { mutableStateOf("1") }; var cost by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf(emptyList<PurchaseDraftLine>()) }; var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Registrar compra") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Proveedor", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        if (suppliers.isNotEmpty()) Choices(listOf("Otro") + suppliers.map { it.nombre }, suppliers.find { it.id == supplierId }?.nombre ?: "Otro") { label -> val supplier = suppliers.find { it.nombre == label }; supplierId = supplier?.id; supplierName = supplier?.nombre.orEmpty() }
        Input("Nombre del proveedor", supplierName, { supplierName = it; if (suppliers.none { s -> s.nombre == it }) supplierId = null })
        Choices(methods.filter { it != "CRÉDITO" }, method) { method = it }
        HorizontalDivider(); Text("Agregar productos", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Input("Buscar producto", query, { query = it })
        products.filter { it.nombre.contains(query, true) }.take(6).forEach { product -> TextButton(onClick = { selected = product; query = product.nombre; cost = initial(product.costo) }, modifier = Modifier.fillMaxWidth()) { Text("${product.nombre} · stock ${formatQuantity(product.stock, product.unidad)}") } }
        selected?.let { product -> Text("Seleccionado: ${product.nombre}"); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Input("Cantidad", quantity, { quantity = it }, true, Modifier.weight(1f)); Input("Costo unitario", cost, { cost = it }, true, Modifier.weight(1f)) }
            OutlinedButton(onClick = { runCatching { val qty = number(quantity); val unitCost = number(cost); require(qty > 0 && unitCost >= 0); lines = lines + PurchaseDraftLine(product, qty, unitCost); selected = null; query = ""; quantity = "1"; cost = "" }.onFailure { error = it.message } }, modifier = Modifier.fillMaxWidth()) { Text("Agregar a la compra") }
        }
        if (lines.isNotEmpty()) { HorizontalDivider(); Text("Productos de la compra", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) }
        lines.forEachIndexed { index, line -> Row(verticalAlignment = Alignment.CenterVertically) { Text("${line.product.nombre}: ${line.quantity} × ${money(line.cost)}", Modifier.weight(1f)); IconButton(onClick = { lines = lines.filterIndexed { i, _ -> i != index } }) { Icon(Icons.Default.Delete, "Quitar") } } }
        if (lines.isNotEmpty()) Text("Total: ${money(lines.sumOf { it.quantity * it.cost })}", style = MaterialTheme.typography.titleLarge)
        Input("Notas", notes, { notes = it }); error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    } }, confirmButton = { Button(enabled = lines.isNotEmpty() && supplierName.isNotBlank() && !vm.busy, onClick = { vm.action("Compra registrada", after = dismiss) { vm.repository.purchase(supplierId, supplierName, lines.map { com.tiketefactura.data.PurchaseLine(it.product.id, it.quantity, it.cost) }, method, notes) } }) { Text("Guardar compra") } }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } })
}

@Composable
private fun SuppliersDialog(vm: MainViewModel, suppliers: List<Proveedor>, dismiss: () -> Unit) {
    var editing by remember { mutableStateOf<Proveedor?>(null) }; var deleting by remember { mutableStateOf<Proveedor?>(null) }
    var name by remember(editing) { mutableStateOf(editing?.nombre.orEmpty()) }; var phone by remember(editing) { mutableStateOf(editing?.telefono.orEmpty()) }; var email by remember(editing) { mutableStateOf(editing?.correo.orEmpty()) }; var notes by remember(editing) { mutableStateOf(editing?.notas.orEmpty()) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Proveedores") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Input("Nombre", name, { name = it }); Input("Teléfono", phone, { phone = it }); Input("Correo", email, { email = it }); Input("Notas", notes, { notes = it })
        Button(onClick = { val current = editing ?: Proveedor(nombre = name); vm.action(after = { editing = null; name = ""; phone = ""; email = ""; notes = "" }) { vm.repository.supplier(current.copy(nombre = name, telefono = phone, correo = email, notas = notes)) } }, enabled = name.isNotBlank()) { Text(if (editing == null) "Agregar proveedor" else "Guardar cambios") }
        HorizontalDivider(); suppliers.forEach { supplier -> Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(supplier.nombre); supplier.telefono?.let { Text(it, style = MaterialTheme.typography.bodySmall) } }; IconButton(onClick = { editing = supplier; name = supplier.nombre; phone = supplier.telefono.orEmpty(); email = supplier.correo.orEmpty(); notes = supplier.notas.orEmpty() }) { Icon(Icons.Default.Edit, "Editar") }; IconButton(onClick = { deleting = supplier }) { Icon(Icons.Default.Delete, "Eliminar") } } }
    } }, confirmButton = { TextButton(onClick = dismiss) { Text("Cerrar") } })
    deleting?.let { supplier -> Confirm("Eliminar proveedor", "¿Eliminar ${supplier.nombre}?", { deleting = null }) { vm.action(after = { deleting = null }) { vm.repository.deleteSupplier(supplier) } } }
}
