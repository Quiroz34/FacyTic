package com.tiketefactura.ui.screens

import androidx.core.content.edit
import androidx.core.net.toUri
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tiketefactura.BuildConfig

private const val ONBOARDING_PREFS = "onboarding"
private const val ONBOARDING_COMPLETED = "tutorial_completed"

internal fun tutorialWasCompleted(context: Context): Boolean =
    context.getSharedPreferences(ONBOARDING_PREFS, Context.MODE_PRIVATE)
        .getBoolean(ONBOARDING_COMPLETED, false)

internal fun completeTutorial(context: Context) {
    context.getSharedPreferences(ONBOARDING_PREFS, Context.MODE_PRIVATE)
        .edit { putBoolean(ONBOARDING_COMPLETED, true) }
}

private data class TutorialStep(
    val title: String,
    val description: String,
    val actions: List<String>,
    val result: String,
    val icon: ImageVector
)

private val tutorialSteps = listOf(
    TutorialStep(
        "Vende sin complicaciones",
        "En pocos minutos tendrás tu negocio listo para cobrar, entregar comprobantes y conocer tus resultados.",
        listOf("Configura tu negocio", "Agrega lo que vendes", "Registra tu primera venta"),
        "Todo queda guardado en tu dispositivo y puedes corregir la configuración después.",
        Icons.Default.RocketLaunch
    ),
    TutorialStep(
        "Haz tuyo el comprobante",
        "Abre Ajustes > Negocio para que cada ticket muestre la identidad correcta.",
        listOf("Escribe el nombre del negocio", "Agrega logo y contacto si los usas", "Elige impuesto y tamaño de papel"),
        "Tu cliente recibirá un comprobante claro y profesional.",
        Icons.Default.Storefront
    ),
    TutorialStep(
        "Agrega productos o servicios",
        "En Catálogo registra solamente lo necesario para comenzar. Podrás completar el resto cuando quieras.",
        listOf("Elige Producto si controla existencias", "Elige Servicio si no usa inventario", "Indica nombre y precio de venta"),
        "Con uno solo ya puedes practicar tu primera venta.",
        Icons.Default.Inventory2
    ),
    TutorialStep(
        "Cobra tu primera venta",
        "En Nueva venta usa el modo rápido para cobrar con menos pasos.",
        listOf("Toca un producto o servicio", "Elige la forma de pago", "Revisa el total y confirma"),
        "El modo completo agrega cliente, nota de venta, crédito, descuento, impuesto y firma opcional.",
        Icons.Default.PointOfSale
    ),
    TutorialStep(
        "Entrega y protege",
        "Al terminar decide cómo recibirá el cliente su comprobante.",
        listOf("Imprime, guarda PDF o envía por WhatsApp", "Consulta ventas y saldos en Historial", "Crea respaldos frecuentes desde Ajustes"),
        "Listo: ya puedes comenzar a trabajar.",
        Icons.Default.Share
    )
)

@Composable
internal fun TutorialDialog(onFinished: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val current = tutorialSteps[step]
    AlertDialog(
        onDismissRequest = {},
        icon = { Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) { Icon(current.icon, null, Modifier.padding(18.dp).size(38.dp), tint = MaterialTheme.colorScheme.primary) } },
        title = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Paso ${step + 1} de ${tutorialSteps.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary); Text(current.title, textAlign = TextAlign.Center) } },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(current.description, textAlign = TextAlign.Center)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                current.actions.forEachIndexed { index, action ->
                    Row(verticalAlignment = Alignment.Top) {
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text("${index + 1}", Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(10.dp)); Text(action, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(current.result, style = MaterialTheme.typography.bodySmall)
                }
            }
            LinearProgressIndicator(progress = { (step + 1f) / tutorialSteps.size }, modifier = Modifier.fillMaxWidth())
        } },
        confirmButton = { Button(onClick = { if (step < tutorialSteps.lastIndex) step++ else onFinished() }) { Text(if (step == tutorialSteps.lastIndex) "Comenzar a vender" else "Continuar") } },
        dismissButton = { if (step > 0) TextButton(onClick = { step-- }) { Text("Atrás") } else TextButton(onClick = onFinished) { Text("Ahora no") } }
    )
}

private data class FrequentlyAskedQuestion(val question: String, val answer: String)
private val questions = listOf(
    FrequentlyAskedQuestion("¿Cómo registro una venta?", "Entra en Nueva venta, selecciona productos, cantidades, cliente y forma de pago. Revisa el total y confirma."),
    FrequentlyAskedQuestion("¿Cómo agrego productos o servicios?", "Abre el Catálogo y toca Agregar producto o servicio. Los productos pueden controlar existencias; los servicios se venden sin inventario."),
    FrequentlyAskedQuestion("¿Cómo configuro la impresora?", "Ve a Ajustes > Ventas y comprobantes > Configurar impresora Bluetooth. Enciende y vincula la impresora antes de buscarla."),
    FrequentlyAskedQuestion("¿Cómo comparto un comprobante?", "Abre Historial, selecciona el comprobante y toca Ver y enviar. Podrás usar WhatsApp, correo u otra aplicación."),
    FrequentlyAskedQuestion("¿Cómo hago un respaldo?", "En Ajustes > Respaldo y exportación toca Guardar respaldo completo. Conserva el archivo en un lugar seguro."),
    FrequentlyAskedQuestion("¿Cómo recupero una suscripción?", "En Ajustes > Suscripción y compras toca Restaurar compras con la misma cuenta de Google usada para pagar.")
)

@Composable
internal fun HelpAndCommunityCard() {
    val context = LocalContext.current
    var showTutorial by remember { mutableStateOf(false) }
    var showQuestions by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    CardBlock("Ayuda y comunidad") {
        Text("Aprende a usar la aplicación, solicita ayuda o compártela con otros negocios.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        HelpAction(Icons.Default.School, "Ver tutorial", "Repite la guía inicial paso a paso") { showTutorial = true }
        HelpAction(Icons.AutoMirrored.Filled.Help, "Preguntas frecuentes", "Ventas, productos, impresión y respaldos") { showQuestions = true }
        HelpAction(Icons.Default.Star, "Calificar en Google Play", "Deja una valoración y un comentario público") { openPlayStore(context) { message = it } }
        HelpAction(Icons.Default.Share, "Compartir aplicación", "Invita a otra persona a probarla") { shareApplication(context) }
        HorizontalDivider()
        Text("Tikete y Factura · versión ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    if (showTutorial) TutorialDialog { showTutorial = false }
    if (showQuestions) FrequentlyAskedQuestionsDialog { showQuestions = false }
}

@Composable
internal fun HelpScreen() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 24.dp)
    ) {
        HelpAndCommunityCard()
    }
}

@Composable
private fun HelpAction(icon: ImageVector, title: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FrequentlyAskedQuestionsDialog(onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Preguntas frecuentes") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            questions.forEach { item ->
                var expanded by remember(item.question) { mutableStateOf(false) }
                Surface(onClick = { expanded = !expanded }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(item.question, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null) }
                        if (expanded) Text(item.answer, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
}

private fun openPlayStore(context: Context, onError: (String) -> Unit) {
    val market = Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri())
    val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=${context.packageName}".toUri())
    runCatching { context.startActivity(market) }.recoverCatching { context.startActivity(web) }.onFailure { onError("No se pudo abrir Google Play.") }
}

private fun shareApplication(context: Context) {
    val url = "https://play.google.com/store/apps/details?id=${context.packageName}"
    val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "Tikete y Factura"); putExtra(Intent.EXTRA_TEXT, "Te recomiendo Tikete y Factura para administrar ventas, inventario y comprobantes.\n$url") }
    context.startActivity(Intent.createChooser(intent, "Compartir Tikete y Factura"))
}
