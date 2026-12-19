package com.tiketefactura.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.tiketefactura.data.BusinessRepository
import com.tiketefactura.data.BusinessRules
import com.tiketefactura.data.local.*
import com.tiketefactura.util.PdfGenerator
import com.tiketefactura.util.Sharing
import kotlinx.coroutines.delay
import kotlin.math.abs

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

@Composable
private fun CompactBarcodeButton(vm: MainViewModel, found: (String) -> Unit) {
    val context = LocalContext.current
    val options = remember { GmsBarcodeScannerOptions.Builder().enableAutoZoom().build() }
    val scanner = remember { GmsBarcodeScanning.getClient(context, options) }
    FilledTonalIconButton(
        onClick = {
            scanner.startScan()
                .addOnSuccessListener { barcode -> barcode.rawValue?.let(found) ?: run { vm.error = "No se pudo leer el código" } }
                .addOnFailureListener { vm.error = "No se pudo abrir el escáner: ${it.message.orEmpty()}" }
        },
        modifier = Modifier.size(54.dp),
        shape = RoundedCornerShape(14.dp)
    ) { Icon(Icons.Default.QrCodeScanner, "Escanear código de barras") }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun SaleScreen(vm: MainViewModel, products: List<Producto>, categories: List<Categoria>, clients: List<Cliente>, company: Empresa?, openProducts: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val preferences = remember { context.getSharedPreferences("quick-sale", android.content.Context.MODE_PRIVATE) }
    var showHint by remember { mutableStateOf(!preferences.getBoolean("sale_hint_seen", false)) }
    var quick by rememberSaveable { mutableStateOf(preferences.getBoolean("quick", true)) }
    var name by rememberSaveable { mutableStateOf("") }; var clientId by rememberSaveable { mutableStateOf<Int?>(null) }
    var method by rememberSaveable { mutableStateOf(preferences.getString("method", "EFECTIVO") ?: "EFECTIVO") }
    var type by rememberSaveable { mutableStateOf(preferences.getString("type", "TICKET") ?: "TICKET") }
    var discount by rememberSaveable { mutableStateOf("0") }; var cash by rememberSaveable { mutableStateOf("") }
    var tax by rememberSaveable(company?.impuestoActivo) { mutableStateOf(company?.impuestoActivo ?: true) }
    var query by rememberSaveable { mutableStateOf("") }; var category by rememberSaveable { mutableStateOf("Todas") }
    var picker by remember { mutableStateOf(false) }; var signature by remember { mutableStateOf(false) }
    var requestSignature by rememberSaveable { mutableStateOf(false) }
    var quantity by remember { mutableStateOf<CartItem?>(null) }; var clear by remember { mutableStateOf(false) }
    var checkoutOpen by remember { mutableStateOf(false) }
    var lastAdded by remember { mutableStateOf<Pair<Producto, Double>?>(null) }
    var lastAddedSeq by remember { mutableIntStateOf(0) }

    val cart = vm.cart
    val cartQtyById = remember(cart) { cart.associate { it.producto.id to it.cantidad } }
    val savedSales by vm.db.cotizacionDao().getAll().collectAsState(initial = emptyList())
    val totalsResult = runCatching {
        BusinessRules.totals(
            cart.map { it.producto.precio to it.cantidad },
            if (quick) 0.0 else number(discount),
            if (tax) company?.impuestoPorcentaje ?: 16.0 else 0.0
        )
    }
    val totals = totalsResult.getOrNull()

    fun addProduct(p: Producto) {
        val before = cartQtyById[p.id] ?: 0.0
        vm.add(p)
        val after = vm.cart.find { it.producto.id == p.id }?.cantidad ?: 0.0
        if (after > before) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            lastAdded = p to before
            lastAddedSeq++
        }
    }

    LaunchedEffect(lastAddedSeq) {
        if (lastAdded != null) {
            delay(2_800L)
            lastAdded = null
        }
    }
    LaunchedEffect(quick, method, type) { preferences.edit { putBoolean("quick", quick).putString("method", method).putString("type", type) } }
    LaunchedEffect(quick) { if (quick && method == "CRÉDITO") method = "EFECTIVO" }
    LaunchedEffect(cart.isEmpty()) { if (cart.isEmpty()) checkoutOpen = false }

    val filtered = remember(products, categories, query, category) {
        products.filter {
            (it.nombre.contains(query, true) || it.codigoBarras.orEmpty().contains(query, true)) &&
                (category == "Todas" || categories.find { c -> c.id == it.categoriaId }?.nombre == category)
        }.take(40)
    }
    val favorites = remember(products) { products.filter { it.favorito }.take(12) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = if (cart.isNotEmpty()) 116.dp else 28.dp)
        ) {
            if (showHint) item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Lightbulb, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Toca un producto para agregarlo", fontWeight = FontWeight.Bold)
                            Text("Cuando termines, pulsa Cobrar en la barra inferior. Usa Venta completa si necesitas cliente, crédito o descuento.", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { showHint = false; preferences.edit { putBoolean("sale_hint_seen", true) } }) { Icon(Icons.Default.Close, "Ocultar consejo") }
                    }
                }
            }

            if (savedSales.any { it.estado == "ABIERTA" }) item {
                CardBlock("Cotizaciones y ventas pendientes") {
                    savedSales.filter { it.estado == "ABIERTA" }.take(5).forEach { saved ->
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("${saved.numero} · ${saved.tipo.lowercase().replaceFirstChar { it.uppercase() }}", fontWeight = FontWeight.SemiBold)
                                Text("${saved.clienteNombre} · ${money(saved.total)} · ${saved.fecha}", style = MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton(onClick = {
                                        vm.loadSavedSale(saved); name = saved.clienteNombre; clientId = saved.clienteId
                                        discount = initial(saved.descuento); tax = saved.impuestoPorcentaje > 0; quick = false; checkoutOpen = true
                                    }) { Text("Cargar") }
                                    TextButton(onClick = { Sharing.text(context, saved.numero, "${saved.tipo} ${saved.numero}\nCliente: ${saved.clienteNombre}\nTotal: ${money(saved.total)}\nFecha: ${saved.fecha}") }) { Text("Compartir") }
                                    TextButton(onClick = { vm.action("Registro eliminado") { vm.db.cotizacionDao().delete(saved) } }) { Text("Eliminar") }
                                }
                            }
                        }
                    }
                }
            }

            // Selector compacto de modo
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModePill(
                        label = "Venta rápida",
                        icon = Icons.Default.Bolt,
                        selected = quick,
                        onClick = { quick = true },
                        modifier = Modifier.weight(1f)
                    )
                    ModePill(
                        label = "Venta completa",
                        icon = Icons.Default.Tune,
                        selected = !quick,
                        onClick = { quick = false },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (!quick) item {
                CardBlock("Cliente y comprobante") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Input("Cliente", name, { name = it; clientId = null }, modifier = Modifier.weight(1f))
                        FilledTonalIconButton(onClick = { picker = true }, modifier = Modifier.size(54.dp), shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Default.PersonSearch, "Seleccionar cliente registrado")
                        }
                    }
                    Choices(listOf("Ticket", "Nota de venta"), if (type == "TICKET") "Ticket" else "Nota de venta") { type = if (it == "Ticket") "TICKET" else "NOTA" }
                    if (type != "TICKET") Text("La nota de venta es un comprobante comercial; no es un CFDI timbrado.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (method == "CRÉDITO" && clientId == null) Text("Selecciona un cliente registrado para crédito", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }

            // Buscador + escáner + categorías
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Input("Buscar producto o código", query, { query = it }, modifier = Modifier.weight(1f))
                        CompactBarcodeButton(vm) { code ->
                            val p = products.find { it.codigoBarras == code }
                            if (p == null) vm.message = "Código no registrado: $code"
                            else { addProduct(p); query = "" }
                        }
                    }
                    if (categories.isNotEmpty()) {
                        Choices(listOf("Todas") + categories.map { it.nombre }, category) { category = it }
                    }
                }
            }

            if (favorites.isNotEmpty() && query.isBlank()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Favoritos", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        favorites.forEach { p ->
                            val qty = cartQtyById[p.id] ?: 0.0
                            AssistChip(
                                onClick = { addProduct(p) },
                                label = { Text(if (qty > 0) "${p.nombre} (${shortQty(qty, p.unidad)})" else "${p.nombre} · ${money(p.precio)}") },
                                leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }
                            )
                        }
                    }
                }
            }

            if (products.isEmpty()) item {
                CardBlock {
                    Empty("Aún no tienes productos en tu catálogo. Crea el primero o carga ejemplos para probar en segundos.")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = openProducts, modifier = Modifier.weight(1f)) { Text("Ir al catálogo") }
                        OutlinedButton(
                            onClick = { vm.action("Productos de ejemplo cargados") { vm.repository.loadSampleProducts() } },
                            modifier = Modifier.weight(1f)
                        ) { Text("Cargar ejemplos") }
                    }
                }
            } else if (filtered.isEmpty()) item {
                Empty("No encontramos productos o servicios con esos filtros. Prueba otra búsqueda.")
            } else {
                items(filtered.chunked(2), key = { row -> row.joinToString("-") { it.id.toString() } }) { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { product ->
                            ProductTile(
                                product = product,
                                inCartQty = cartQtyById[product.id] ?: 0.0,
                                enabled = !vm.busy,
                                onClick = { addProduct(product) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (products.size > 40 && query.isBlank()) item {
                    Text("Usa el buscador para encontrar más productos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Barra fija inferior + aviso rápido "Agregado · Deshacer"
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AnimatedVisibility(
                visible = lastAdded != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                lastAdded?.let { (addedProduct, previousQty) ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        shadowElevation = 4.dp
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.inversePrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Agregado: ${addedProduct.nombre}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            TextButton(
                                onClick = {
                                    vm.quantity(addedProduct, previousQty)
                                    lastAdded = null
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary)
                            ) { Text("Deshacer", fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = cart.isNotEmpty(),
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it }
            ) {
                val totalUnits = cart.sumOf { if (it.producto.unidad == BusinessRepository.UNIT_PIECE) it.cantidad else 1.0 }
                val countLabel = if (totalUnits == 1.0) "1 artículo" else "${totalUnits.toInt().coerceAtLeast(cart.size)} artículos"
                Surface(
                    onClick = { checkoutOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 6.dp
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f)) {
                            Icon(Icons.Default.ShoppingCart, null, Modifier.padding(8.dp).size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(countLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f))
                            Text(totals?.let { money(it.total) } ?: "Revisar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.onPrimary) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("COBRAR", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (checkoutOpen && cart.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { checkoutOpen = false }, sheetState = sheetState) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Carrito y cobro", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { clear = true }) { Text("Vaciar") }
                }

                // Lista del carrito
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cart.forEach { item ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.producto.nombre, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${money(item.producto.precio)} · Subtotal ${money(BusinessRules.lineTotal(item.producto.precio, item.cantidad))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = {
                                    val step = if (item.producto.unidad == BusinessRepository.UNIT_PIECE) 1.0 else 0.1
                                    vm.quantity(item.producto, BusinessRules.quantity((item.cantidad - step).coerceAtLeast(0.0)))
                                }) { Icon(Icons.Default.RemoveCircleOutline, "Restar") }
                                TextButton(onClick = { quantity = item }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text(shortQty(item.cantidad, item.producto.unidad), fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { vm.add(item.producto) }) { Icon(Icons.Default.AddCircleOutline, "Sumar") }
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Forma de pago con íconos en FlowRow (nunca se corta el texto)
                Text("Forma de pago", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val availableMethods = if (quick) methods.filterNot { it == "CRÉDITO" } else methods
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    availableMethods.forEach { m ->
                        val (label, icon) = paymentMethodMeta(m)
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(label) },
                            leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
                if (method == "CRÉDITO" && clientId == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Selecciona un cliente para vender a crédito.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { picker = true }) { Text("Elegir") }
                    }
                }

                if (!quick) {
                    Input("Descuento en importe", discount, { discount = it }, true)
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Impuesto ${company?.impuestoPorcentaje ?: 16.0}%", Modifier.weight(1f)); Switch(tax, { tax = it }) }
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Solicitar firma del cliente", Modifier.weight(1f)); Switch(requestSignature, { requestSignature = it }) }
                }

                // Efectivo: pago exacto por defecto
                val cashTrimmed = cash.trim()
                val cashValue = cashTrimmed.replace(',', '.').toDoubleOrNull()
                val isExactCash = cashTrimmed.isBlank()
                val effectiveCash = when {
                    method != "EFECTIVO" -> 0.0
                    isExactCash -> totals?.total ?: 0.0
                    else -> cashValue ?: -1.0
                }
                val cashInsufficient = method == "EFECTIVO" && !isExactCash && totals != null && (cashValue == null || cashValue < totals.total)

                if (method == "EFECTIVO" && totals != null) {
                    Text("Efectivo recibido", style = MaterialTheme.typography.labelLarge)
                    val suggestions = listOf(
                        kotlin.math.ceil(totals.total / 50.0) * 50.0,
                        kotlin.math.ceil(totals.total / 100.0) * 100.0,
                        200.0, 500.0, 1000.0
                    ).filter { it > totals.total }.distinct().take(3)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = isExactCash,
                            onClick = { cash = "" },
                            label = { Text("Exacto (${money(totals.total)})") },
                            shape = RoundedCornerShape(12.dp)
                        )
                        suggestions.forEach { amount ->
                            val selected = !isExactCash && cashValue == amount
                            FilterChip(
                                selected = selected,
                                onClick = { cash = initial(amount) },
                                label = { Text(money(amount)) },
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                    Input(
                        "Otro monto (deja vacío para pago exacto)",
                        cash,
                        { cash = it },
                        true,
                        isError = cashInsufficient,
                        supportingText = if (cashInsufficient) "El importe debe cubrir el total de la venta." else null
                    )
                    val change = (effectiveCash - totals.total).coerceAtLeast(0.0)
                    if (!isExactCash && !cashInsufficient) {
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Cambio a entregar", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text(money(change), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                }

                // Totales
                totals?.let {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (it.discount > 0 || it.tax > 0) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Subtotal", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(it.subtotal)) }
                                if (it.discount > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Descuento", color = MaterialTheme.colorScheme.onSurfaceVariant); Text("-${money(it.discount)}") }
                                if (it.tax > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Impuesto", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(it.tax)) }
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Total a cobrar", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(money(it.total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                if (totals == null) Text(totalsResult.exceptionOrNull()?.message ?: "Revisa los importes", color = MaterialTheme.colorScheme.error)

                val cashReady = method != "EFECTIVO" || (!cashInsufficient && totals != null && effectiveCash >= totals.total)
                Button(
                    enabled = !vm.busy && totals != null && cashReady && (method != "CRÉDITO" || clientId != null),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    shape = RoundedCornerShape(14.dp),
                    onClick = {
                        try {
                            val totalToCharge = totals!!
                            val cashToSend = if (method == "EFECTIVO") effectiveCash else 0.0
                            if (method == "EFECTIVO") require(cashToSend >= totalToCharge.total) { "El efectivo recibido no cubre el total" }
                            if (!quick && requestSignature) {
                                checkoutOpen = false
                                signature = true
                            } else {
                                vm.sale(
                                    if (quick) "Consumidor final" else name,
                                    if (quick) null else clientId,
                                    if (quick) "TICKET" else type,
                                    method,
                                    if (quick) 0.0 else number(discount),
                                    tax,
                                    cashToSend,
                                    null
                                ) { name = ""; clientId = null; discount = "0"; cash = ""; checkoutOpen = false }
                            }
                        } catch (e: Exception) { vm.error = e.message }
                    }
                ) {
                    Icon(Icons.Default.CheckCircle, null)
                    Spacer(Modifier.width(8.dp))
                    Text(totals?.let { "Cobrar ${money(it.total)}" } ?: "Cobrar", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                if (!quick && totals != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.action("Venta pendiente guardada", after = { vm.clear(); checkoutOpen = false }) { vm.repository.saveQuote(cart.map { com.tiketefactura.data.SaleLine(it.producto.id, it.cantidad) }, name, clientId, number(discount), tax, "PENDIENTE") } }, modifier = Modifier.weight(1f)) { Text("Guardar pendiente") }
                        OutlinedButton(onClick = { vm.action("Cotización guardada", after = { vm.clear(); checkoutOpen = false }) { vm.repository.saveQuote(cart.map { com.tiketefactura.data.SaleLine(it.producto.id, it.cantidad) }, name, clientId, number(discount), tax, "COTIZACIÓN") } }, modifier = Modifier.weight(1f)) { Text("Cotizar") }
                    }
                }
            }
        }
    }

    if (picker) SearchClientDialog(clients, { picker = false }) { c -> name = c.nombre; clientId = c.id; picker = false }
    quantity?.let { item -> FormDialog("Cantidad de ${item.producto.nombre}", listOf(Field("q", if (item.producto.unidad == "PZA") "Piezas (número entero)" else "${unitName(item.producto.unidad)} (admite decimales, por ejemplo 0.5)", initial(item.cantidad), true)), { quantity = null }) { values, close -> vm.quantity(item.producto, number(values.getValue("q"))); close() } }
    if (clear) Confirm("Vaciar carrito", "Se quitarán los productos de esta venta.", { clear = false }) { vm.clear(); clear = false; checkoutOpen = false }
    if (signature) SignatureDialog({ signature = false }) { signed ->
        val total = totals?.total ?: 0.0
        val cashToSend = if (method == "EFECTIVO") { if (cash.isBlank()) total else number(cash) } else 0.0
        vm.sale(name, clientId, type, method, number(discount), tax, cashToSend, signed) { name = ""; clientId = null; discount = "0"; cash = ""; signature = false }
    }
}

@Composable
private fun ModePill(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val tileAccentColors = listOf(
    Color(0xFF0E7C66), Color(0xFF2563EB), Color(0xFF7C3AED),
    Color(0xFFD97706), Color(0xFFDB2777), Color(0xFF0891B2)
)

@Composable
private fun ProductTile(product: Producto, inCartQty: Double, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val selected = inCartQty > 0.0
    val accent = remember(product.nombre) { tileAccentColors[abs(product.nombre.hashCode()) % tileAccentColors.size] }
    val bitmap = remember(product.imagen) { product.imagen?.let { PdfGenerator.bitmap(it)?.asImageBitmap() } }
    val isService = product.tipo == BusinessRepository.TYPE_SERVICE
    val lowStock = !isService && product.stock <= product.stockMinimo

    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f) else MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 2.dp else 0.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        Image(bitmap, product.nombre, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Text(
                            product.nombre.trim().take(1).uppercase().ifBlank { "?" },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                }
                Text(
                    product.nombre,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    money(product.precio),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    if (isService) "Servicio" else "Disp: ${formatQuantity(product.stock, product.unidad)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (lowStock) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 2.dp
                ) {
                    Text(
                        shortQty(inCartQty, product.unidad),
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

internal fun paymentMethodMeta(method: String): Pair<String, ImageVector> = when (method) {
    "EFECTIVO" -> "Efectivo" to Icons.Default.Payments
    "TARJETA" -> "Tarjeta" to Icons.Default.CreditCard
    "TRANSFERENCIA" -> "Transferencia" to Icons.Default.AccountBalance
    "CRÉDITO" -> "Crédito" to Icons.Default.Person
    else -> method to Icons.Default.Payments
}

private fun shortQty(value: Double, unit: String): String {
    val clean = java.math.BigDecimal.valueOf(BusinessRules.quantity(value)).stripTrailingZeros().toPlainString()
    return if (unit == BusinessRepository.UNIT_PIECE) clean else "$clean ${unitName(unit)}"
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
