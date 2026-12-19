package com.tiketefactura.ui.screens

import androidx.core.content.edit
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiketefactura.data.BusinessRepository
import com.tiketefactura.data.BusinessRules
import com.tiketefactura.data.local.*
import com.tiketefactura.util.*
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDate

@Composable
internal fun ExpensesScreen(vm: MainViewModel, expenses: List<Gasto>) {
    var add by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf<Gasto?>(null) }
    var editing by remember { mutableStateOf<Gasto?>(null) }
    val monthStart = LocalDate.now().withDayOfMonth(1)
    val monthTotal = expenses.filter { g -> g.monto > 0 && BusinessRules.datePart(g.fecha)?.let { !it.isBefore(monthStart) } == true }.sumOf { it.monto }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Gastos de este mes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(money(monthTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Button(onClick = { add = true }, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Registrar")
                }
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (expenses.isEmpty()) item { Empty("Aún no hay gastos registrados", "Registrar primer gasto") { add = true } }
            items(expenses, key = { it.id }) { g ->
                val (methodLabel, _) = paymentMethodMeta(g.metodo)
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(g.descripcion, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${g.categoria} · $methodLabel · ${g.fecha}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(money(g.monto), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        }
                        if (g.monto < 0) Text("Abono antiguo: excluido de los gastos y del resultado estimado", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { editing = g }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Editar", style = MaterialTheme.typography.labelMedium) }
                            TextButton(onClick = { deleting = g }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Eliminar", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
    if (add) ExpenseEditor(vm, null) { add = false }
    editing?.let { ExpenseEditor(vm, it) { editing = null } }
    deleting?.let { g -> Confirm("Eliminar gasto", "¿Eliminar ${g.descripcion} por ${money(g.monto)}?", { deleting = null }) { vm.action(after = { deleting = null }) { vm.repository.deleteExpense(g) } } }
}
@Composable
private fun ExpenseEditor(vm: MainViewModel, existing: Gasto?, dismiss: () -> Unit) {
    var description by remember { mutableStateOf(existing?.descripcion.orEmpty()) }; var value by remember { mutableStateOf(existing?.monto?.let(::initial).orEmpty()) }; var category by remember { mutableStateOf(existing?.categoria ?: "Mercancía") }; var method by remember { mutableStateOf(existing?.metodo ?: "EFECTIVO") }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (existing == null) "Registrar gasto" else "Editar gasto") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Input("Descripción", description, { description = it }); Input("Monto", value, { value = it }, true)
        Choices(listOf("Mercancía", "Servicios", "Renta", "Otros"), category) { category = it }; Choices(methods.filter { it != "CRÉDITO" }, method) { method = it }
    } }, confirmButton = { TextButton(onClick = { try { val amount = number(value); vm.action(after = dismiss) { vm.repository.expense(description, amount, category, method, existing?.id ?: 0) } } catch (e: Exception) { vm.error = e.message } }) { Text("Guardar") } }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } })
}
@Composable
internal fun CashScreen(vm: MainViewModel, boxes: List<Caja>, docs: List<DocumentoConItems>, payments: List<Abono>, expenses: List<Gasto>, refunds: List<Reembolso>) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }; var close by remember { mutableStateOf(false) }
    val active = boxes.find { it.cierre == null }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { CardBlock(if (active == null) "Caja cerrada" else "Caja #${active.id} abierta") {
            if (active == null) Button(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("Abrir caja") } else {
                val expected = BusinessRepository.expectedCash(active, docs, payments, expenses, refunds)
                val byMethod = methods.filter { it != "CRÉDITO" }.map { m ->
                    val collected = docs.filter { it.documento.cajaId == active.id && it.documento.metodoPago == m }.sumOf { it.documento.total } +
                        payments.filter { it.cajaId == active.id && it.metodo == m }.sumOf { it.monto } -
                        refunds.filter { it.cajaId == active.id && it.metodo == m }.sumOf { it.monto }
                    paymentMethodMeta(m).first to collected
                }
                val cashExpenses = expenses.filter { it.cajaId == active.id && it.monto > 0 && it.metodo == "EFECTIVO" }.sumOf { it.monto }
                Text("Apertura: ${active.apertura}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Fondo inicial", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(active.fondo), fontWeight = FontWeight.SemiBold) }
                byMethod.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Cobros $label", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(value), fontWeight = FontWeight.SemiBold) }
                }
                if (cashExpenses > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Gastos en efectivo", color = MaterialTheme.colorScheme.onSurfaceVariant); Text("-${money(cashExpenses)}", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold) }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Efectivo esperado", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(money(expected), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { close = true }, modifier = Modifier.weight(1f)) { Text("Cerrar caja") }
                    OutlinedButton(onClick = {
                        val lines = buildString {
                            appendLine("Corte parcial Caja #${active.id}")
                            appendLine("Apertura: ${active.apertura}")
                            appendLine("Fondo inicial: ${money(active.fondo)}")
                            byMethod.forEach { (l, v) -> appendLine("Cobros $l: ${money(v)}") }
                            if (cashExpenses > 0) appendLine("Gastos efectivo: -${money(cashExpenses)}")
                            append("Efectivo esperado: ${money(expected)}")
                        }
                        Sharing.text(context, "Corte de caja #${active.id}", lines)
                    }) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Compartir") }
                }
            }
            Text("Abre la caja antes de cobrar. Las operaciones realizadas sin caja abierta quedan fuera de sus cierres.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        items(boxes.filter { it.cierre != null }, key = { it.id }) { c ->
            val diff = (c.contado ?: 0.0) - (c.esperado ?: 0.0)
            val diffLabel = when {
                kotlin.math.abs(diff) < 0.005 -> "Exacto"
                diff > 0 -> "Sobrante +${money(diff)}"
                else -> "Faltante ${money(diff)}"
            }
            val diffColor = when {
                kotlin.math.abs(diff) < 0.005 -> MaterialTheme.colorScheme.primary
                diff > 0 -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.error
            }
            CardBlock("Cierre #${c.id}") {
                Text("${c.apertura} → ${c.cierre}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Esperado: ${money(c.esperado ?: 0.0)}"); Text("Contado: ${money(c.contado ?: 0.0)}", fontWeight = FontWeight.SemiBold) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(diffLabel, color = diffColor, fontWeight = FontWeight.Bold)
                    TextButton(onClick = {
                        val summary = "Cierre de caja #${c.id}\n${c.apertura} → ${c.cierre}\nFondo: ${money(c.fondo)}\nEsperado: ${money(c.esperado ?: 0.0)}\nContado: ${money(c.contado ?: 0.0)}\nResultado: $diffLabel"
                        Sharing.text(context, "Cierre de caja #${c.id}", summary)
                    }) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Compartir corte") }
                }
            }
        }
        if (refunds.isNotEmpty()) item { Text("Reembolsos", style = MaterialTheme.typography.titleLarge) }
        items(refunds, key = { "refund-${it.id}" }) { r -> CardBlock("Reembolso #${r.id}") {
            Text("Venta #${r.documentoId} · ${money(r.monto)} · ${paymentMethodMeta(r.metodo).first}")
            Text("${r.fecha} · Caja ${r.cajaId ?: "sin caja"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(r.motivo)
        } }
    }
    if (open) FormDialog("Abrir caja", listOf(Field("f", "Fondo inicial de efectivo", "0", true)), { open = false }) { v, dismiss -> val f = number(v.getValue("f")); vm.action(after = dismiss) { vm.repository.openBox(f) } }
    if (close) FormDialog("Cerrar caja", listOf(Field("c", "Efectivo contado", "", true)), { close = false }) { v, dismiss -> val c = number(v.getValue("c")); vm.action(after = dismiss) { vm.repository.closeBox(c) } }
}

@Composable
internal fun SettingsScreen(vm: MainViewModel, company: Empresa?, docs: List<DocumentoConItems>) {
    val context = LocalContext.current
    val backupPreferences = remember { context.getSharedPreferences("backup_status", android.content.Context.MODE_PRIVATE) }
    val appearancePreferences = remember { context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE) }
    var lastBackup by remember { mutableStateOf(backupPreferences.getString("last_backup", null)) }
    var lastAutoBackup by remember { mutableStateOf(backupPreferences.getString("last_auto_backup", null)) }
    var name by rememberSaveable { mutableStateOf("") }; var ruc by rememberSaveable { mutableStateOf("") }; var address by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }; var slogan by rememberSaveable { mutableStateOf("") }; var footer by rememberSaveable { mutableStateOf("") }
    var showContact by rememberSaveable { mutableStateOf(true) }; var emergencyPhone by rememberSaveable { mutableStateOf("") }; var showEmergency by rememberSaveable { mutableStateOf(false) }
    var tax by rememberSaveable { mutableStateOf(true) }; var rate by rememberSaveable { mutableStateOf("16") }; var noStock by rememberSaveable { mutableStateOf(false) }
    var paper by rememberSaveable { mutableStateOf("A4") }; var logo by remember { mutableStateOf<String?>(null) }; var restore by remember { mutableStateOf<String?>(null) }
    var printer by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf("Negocio") }
    var palette by rememberSaveable { mutableStateOf(appearancePreferences.getString("palette", "Esmeralda") ?: "Esmeralda") }
    var darkMode by rememberSaveable { mutableStateOf(appearancePreferences.getBoolean("dark", false)) }
    var roundedStyle by rememberSaveable { mutableStateOf(appearancePreferences.getBoolean("rounded", true)) }
    LaunchedEffect(company) { company?.let { name = it.nombre; ruc = it.ruc.orEmpty(); address = it.direccion.orEmpty(); phone = it.telefono.orEmpty(); slogan = it.eslogan.orEmpty(); footer = it.mensajePie.orEmpty(); showContact = it.mostrarContactoTicket; emergencyPhone = it.telefonoEmergencia.orEmpty(); showEmergency = it.mostrarEmergenciaTicket; tax = it.impuestoActivo; rate = initial(it.impuestoPorcentaje); noStock = it.permitirSinStock; paper = it.formatoPapel; logo = it.logoUri } }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) {
        var encoded: String? = null
        vm.action("Logo cargado; guarda los ajustes", after = { logo = encoded }) {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / 800).coerceAtLeast(1) }
            val bitmap = context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, options) } ?: error("No se pudo leer la imagen")
            encoded = PdfGenerator.encode(bitmap); bitmap.recycle()
        }
    } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) {
        val savedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
        vm.action("Respaldo guardado", after = { lastBackup = savedAt; backupPreferences.edit { putString("last_backup", savedAt) } }) {
            val json = BackupManager.export(vm.db)
            context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(json) }
        }
    } }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) {
        var text = ""; vm.action("Respaldo leído; confirma la restauración", after = { restore = text }) { text = BackupManager.read(context, uri) }
    } }
    val recoveryExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.action("Copia de recuperación guardada") {
        val file = File(context.filesDir, "respaldo-antes-de-restaurar.json"); require(file.exists()) { "Todavía no hay copia de recuperación" }
        context.contentResolver.openOutputStream(uri, "wt")!!.use { output -> file.inputStream().use { it.copyTo(output) } }
    } }
    val autoBackupExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.action("Respaldo automático exportado") {
        val latest = File(context.filesDir, "automatic-backups").listFiles { file -> file.extension == "json" }?.maxByOrNull { it.lastModified() }
            ?: error("Todavía no se ha creado un respaldo automático")
        context.contentResolver.openOutputStream(uri, "wt")!!.use { output -> latest.inputStream().use { it.copyTo(output) } }
    } }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.message = if (granted) "Alertas de inventario activadas" else "Las alertas seguirán visibles dentro de la aplicación"
    }
    fun saveSettings() {
        try {
            require(name.isNotBlank()) { "Escribe el nombre del negocio" }
            require(!showEmergency || emergencyPhone.isNotBlank()) { "Escribe el número de emergencia o desactiva su impresión" }
            val updated = Empresa(nombre = name.trim(), ruc = ruc, direccion = address, telefono = phone, eslogan = slogan, mensajePie = footer, logoUri = logo, impuestoActivo = tax, impuestoPorcentaje = number(rate), permitirSinStock = noStock, formatoPapel = paper, mostrarContactoTicket = showContact, telefonoEmergencia = emergencyPhone.trim(), mostrarEmergenciaTicket = showEmergency)
            vm.action("Ajustes guardados") { vm.repository.company(updated) }
        } catch (e: Exception) { vm.error = e.message }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("¿Qué deseas configurar?", style = MaterialTheme.typography.titleMedium)
            Choices(listOf("Negocio", "Apariencia", "Ventas", "Datos", "Plan", "Ayuda"), section) { section = it }
        }
        if (section == "Negocio") item { CardBlock("Datos del negocio") {
            Text("Esta información identifica tu negocio y puede aparecer en los comprobantes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LogoPreview(logo, Modifier.size(80.dp))
            Input("Nombre del negocio", name, { name = it }); Input("RFC", ruc, { ruc = it }); Input("Dirección", address, { address = it })
            Input("Teléfono", phone, { phone = it }); Input("Eslogan", slogan, { slogan = it }); Input("Mensaje al pie", footer, { footer = it })
            TextButton(onClick = { logoPicker.launch("image/*") }) { Text(if (logo == null) "Agregar logo" else "Cambiar logo cargado") }; if (logo != null) TextButton(onClick = { logo = null }) { Text("Quitar logo") }
            Button(onClick = ::saveSettings, modifier = Modifier.fillMaxWidth()) { Text("Guardar datos del negocio") }
        } }
        if (section == "Apariencia") item { CardBlock("Personaliza la aplicación") {
            Text("Elige cómo quieres ver la aplicación. Los cambios se aplican de inmediato y no modifican tus ventas.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Color principal", fontWeight = FontWeight.Bold)
            Choices(listOf("Esmeralda", "Azul", "Morado", "Naranja"), palette) { selected ->
                palette = selected; appearancePreferences.edit { putString("palette", selected) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Modo oscuro", fontWeight = FontWeight.SemiBold); Text("Reduce el brillo en lugares con poca luz", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Switch(darkMode, { enabled -> darkMode = enabled; appearancePreferences.edit { putBoolean("dark", enabled) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Diseño redondeado", fontWeight = FontWeight.SemiBold); Text(if (roundedStyle) "Aspecto amable y moderno" else "Aspecto compacto y directo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Switch(roundedStyle, { enabled -> roundedStyle = enabled; appearancePreferences.edit { putBoolean("rounded", enabled) } })
            }
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) { Text("Vista previa", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary); Text("Así se verán los elementos destacados."); Button(onClick = {}, modifier = Modifier.padding(top = 8.dp)) { Text("Botón principal") } }
            }
            TextButton(onClick = {
                palette = "Esmeralda"; darkMode = false; roundedStyle = true
                appearancePreferences.edit { clear() }
            }, modifier = Modifier.fillMaxWidth()) { Text("Restaurar apariencia original") }
        } }
        if (section == "Ventas") item { CardBlock("Ventas y comprobantes") {
            Text("Define cómo se calculan y se imprimen tus ventas.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Teléfonos en el ticket", fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Mostrar número de contacto", Modifier.weight(1f)); Switch(showContact, { showContact = it }) }
            Input("Número de emergencia", emergencyPhone, { emergencyPhone = it })
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Mostrar número de emergencia", Modifier.weight(1f)); Switch(showEmergency, { showEmergency = it }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Impuesto activo", Modifier.weight(1f)); Switch(tax, { tax = it }) }; Input("Porcentaje de impuesto", rate, { rate = it }, true)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Permitir ventas sin stock", Modifier.weight(1f)); Switch(noStock, { noStock = it }) }
            Text("Papel: A4 o ticket en mm"); Choices(listOf("A4", "58", "80"), paper) { paper = it }
            OutlinedButton(onClick = { printer = true }, modifier = Modifier.fillMaxWidth()) { Text("Configurar impresora Bluetooth") }
            Button(onClick = ::saveSettings, modifier = Modifier.fillMaxWidth()) { Text("Guardar configuración de ventas") }
        } }
        if (section == "Datos") item { CardBlock("Respaldo y exportación") {
            Text("El respaldo incluye clientes, ventas, inventario, caja, ajustes, logos y firmas guardados en esta versión.")
            Text(lastBackup?.let { "Último respaldo guardado: $it" } ?: "Todavía no has guardado un respaldo en este dispositivo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(lastAutoBackup?.let { "Respaldo automático interno: ${it.replace('T', ' ').take(16)}" } ?: "El respaldo automático se creará diariamente y conservará las siete copias más recientes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { export.launch("TiketeFactura-${LocalDate.now()}.json") }, modifier = Modifier.fillMaxWidth()) { Text("Guardar respaldo completo") }
            FilledTonalButton(onClick = {
                vm.action("Respaldo listo para enviar") {
                    val file = File(context.cacheDir, "TiketeFactura-respaldo-${LocalDate.now()}.json")
                    file.writeText(BackupManager.export(vm.db))
                    withContext(Dispatchers.Main) { Sharing.file(context, file, "application/json") }
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Compartir respaldo (WhatsApp / Drive / Correo)")
            }
            OutlinedButton(onClick = { lastAutoBackup = backupPreferences.getString("last_auto_backup", null); autoBackupExport.launch("TiketeFactura-automatico-${LocalDate.now()}.json") }, modifier = Modifier.fillMaxWidth()) { Text("Exportar último respaldo automático") }
            OutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth()) { Text("Restaurar respaldo") }
            TextButton(onClick = { recoveryExport.launch("TiketeFactura-recuperacion.json") }, modifier = Modifier.fillMaxWidth()) { Text("Exportar copia de recuperación") }
            TextButton(onClick = { vm.action("CSV preparado") { val f = File(context.cacheDir, "Ventas.csv"); f.writeText(Sharing.csv(docs)); withContext(Dispatchers.Main) { Sharing.file(context, f, "text/csv") } } }, modifier = Modifier.fillMaxWidth()) { Text("Exportar ventas para Excel") }
            if (android.os.Build.VERSION.SDK_INT >= 33) TextButton(onClick = { notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) { Text("Activar alertas de inventario") }
        } }
        if (section == "Plan") item { SubscriptionCard() }
        if (section == "Ayuda") item { HelpAndCommunityCard() }
    }
    restore?.let { text -> Confirm("Reemplazar datos con respaldo", "Se reemplazarán los datos locales. Primero se conservará una copia de recuperación dentro de la aplicación. Restaura un respaldo que hayas creado y reconocido.", { restore = null }) {
        vm.action("Respaldo restaurado", after = { restore = null; vm.clear(); vm.receipt = null; vm.paymentReceipt = null }) {
            val recovery = BackupManager.export(vm.db); File(context.filesDir, "respaldo-antes-de-restaurar.json").writeText(recovery); BackupManager.restore(vm.db, text)
        }
    } }
    if (printer) PrinterDialog(vm, null, company) { printer = false }
}
