package com.tiketefactura.ui.screens

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.revenuecat.purchases.CacheFetchPolicy
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesError
import com.revenuecat.purchases.interfaces.ReceiveCustomerInfoCallback
import com.revenuecat.purchases.ui.revenuecatui.ExperimentalPreviewRevenueCatUIPurchasesAPI
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialog
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialogOptions
import com.tiketefactura.BuildConfig
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

private const val ACCESS_PREFS = "subscription_access"
private const val TRIAL_STARTED_AT = "trial_started_at"
private const val PREMIUM_VERIFIED_AT = "premium_verified_at"
private const val PREMIUM_VALID_UNTIL = "premium_valid_until"
private const val HAD_PREMIUM = "had_premium"
private const val LAST_TRUSTED_TIME = "last_trusted_time"
private const val SERVER_TIME = "server_time"
private const val SERVER_ELAPSED = "server_elapsed_realtime"

/** Tiempo máximo que un Premium ya verificado puede usarse sin conexión. */
private val PREMIUM_OFFLINE_GRACE = TimeUnit.DAYS.toMillis(3)
/** Cada cuánto se vuelve a consultar Google Play/RevenueCat mientras la app sigue abierta. */
private val SERVER_RECHECK_INTERVAL = TimeUnit.MINUTES.toMillis(30)
/** Cada cuánto se reevalúa localmente si el acceso ya venció. */
private val LOCAL_TICK = TimeUnit.MINUTES.toMillis(1)

private enum class LockReason { TRIAL_ENDED, SUBSCRIPTION_EXPIRED, OFFLINE, NOT_CONFIGURED }

/**
 * Protege toda la aplicación.
 *
 * Reglas:
 * - La prueba gratuita ocurre una sola vez por dispositivo. Su inicio es `firstSeen` de RevenueCat
 *   (servidor) y localmente sólo puede adelantarse, nunca reiniciarse ni extenderse.
 * - Al terminar la prueba, o al vencer la suscripción, se bloquea toda la app aunque esté abierta.
 * - Retrasar el reloj del teléfono no devuelve acceso: se usa la hora más alta que se haya visto.
 * - Sin conexión sólo se respeta un Premium verificado hace menos de 3 días y sin vencer.
 */
@OptIn(ExperimentalPreviewRevenueCatUIPurchasesAPI::class)
@Composable
internal fun SubscriptionGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configured = BuildConfig.REVENUECAT_GOOGLE_API_KEY.isNotBlank()
    // Sin clave sólo se permite trabajar en builds de depuración. Un release falla cerrado.
    val debugBypass = BuildConfig.DEBUG && !configured

    var accessUntil by remember { mutableLongStateOf(if (configured) 0L else storedAccessUntil(context)) }
    var now by remember { mutableLongStateOf(trustedNow(context)) }
    var accessResolved by remember { mutableStateOf(!configured) }
    var lastServerCheck by remember { mutableLongStateOf(0L) }
    var offline by remember { mutableStateOf(false) }
    var showPaywall by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun applyCustomerInfo(customerInfo: CustomerInfo) {
        accessUntil = saveCustomerInfo(context, customerInfo)
        now = trustedNow(context)
        offline = false
        lastServerCheck = System.currentTimeMillis()
        accessResolved = true
    }

    fun applyOffline() {
        accessUntil = storedAccessUntil(context)
        now = trustedNow(context)
        offline = true
        accessResolved = true
    }

    fun refreshEntitlement(onDone: (() -> Unit)? = null) {
        if (!configured) return
        // Siempre se consulta al servidor: una caché vieja podría mostrar un plan ya vencido.
        Purchases.sharedInstance.getCustomerInfo(CacheFetchPolicy.FETCH_CURRENT, object : ReceiveCustomerInfoCallback {
            override fun onReceived(customerInfo: CustomerInfo) {
                applyCustomerInfo(customerInfo)
                onDone?.invoke()
            }
            override fun onError(error: PurchasesError) {
                applyOffline()
                onDone?.invoke()
            }
        })
    }

    LaunchedEffect(configured) { refreshEntitlement() }

    // Al volver a la app se revalida (por ejemplo, después de cancelar o renovar en Google Play).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        now = trustedNow(context)
        if (accessResolved && System.currentTimeMillis() - lastServerCheck > TimeUnit.MINUTES.toMillis(5)) {
            refreshEntitlement()
        }
    }

    // Reloj local: bloquea en cuanto vence la prueba o el plan, aunque la app no se cierre.
    LaunchedEffect(accessUntil) {
        while (true) {
            now = trustedNow(context)
            val remaining = accessUntil - now
            if (remaining <= 0) break
            delay(minOf(remaining, LOCAL_TICK))
        }
    }

    // Revalidación periódica con el servidor mientras la app permanece abierta.
    LaunchedEffect(configured) {
        if (!configured) return@LaunchedEffect
        while (true) {
            delay(SERVER_RECHECK_INTERVAL)
            refreshEntitlement()
        }
    }

    val permitted = debugBypass || (accessResolved && now < accessUntil)
    when {
        !accessResolved -> SubscriptionLoadingScreen()
        permitted -> content()
        else -> SubscriptionLockedScreen(
            reason = when {
                !configured -> LockReason.NOT_CONFIGURED
                offline && !hasStoredTrialOrPremium(context) -> LockReason.OFFLINE
                hadPremium(context) -> LockReason.SUBSCRIPTION_EXPIRED
                else -> LockReason.TRIAL_ENDED
            },
            busy = busy,
            message = message,
            onBuy = { message = null; showPaywall = true },
            onRetry = {
                busy = true; message = null
                refreshEntitlement {
                    busy = false
                    if (offline) message = "Sigue sin haber conexión. Inténtalo de nuevo en unos momentos."
                }
            },
            onRestore = {
                busy = true; message = null
                Purchases.sharedInstance.restorePurchases(object : ReceiveCustomerInfoCallback {
                    override fun onReceived(customerInfo: CustomerInfo) {
                        busy = false
                        applyCustomerInfo(customerInfo)
                        message = if (trustedNow(context) < accessUntil) "Compra restaurada" else "No se encontró un plan activo en esta cuenta de Google Play."
                    }
                    override fun onError(error: PurchasesError) {
                        busy = false
                        message = "No pudimos restaurar la compra. Revisa tu conexión y la cuenta de Google Play."
                    }
                })
            }
        )
    }

    if (showPaywall && configured) {
        PaywallDialog(
            PaywallDialogOptions.Builder()
                .setRequiredEntitlementIdentifier(PREMIUM_ENTITLEMENT)
                .setShouldDisplayBlock { true }
                .setDismissRequest { showPaywall = false; refreshEntitlement() }
                .build()
        )
    }
}

@Composable
private fun SubscriptionLoadingScreen() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun SubscriptionLockedScreen(
    reason: LockReason,
    busy: Boolean,
    message: String?,
    onBuy: () -> Unit,
    onRetry: () -> Unit,
    onRestore: () -> Unit
) {
    val (title, body) = when (reason) {
        LockReason.TRIAL_ENDED -> "Terminó tu prueba gratuita" to
            "La prueba gratuita sólo se ofrece una vez. Para seguir usando Tikete y Factura, elige tu plan Premium."
        LockReason.SUBSCRIPTION_EXPIRED -> "Tu suscripción venció" to
            "Renueva tu plan Premium para volver a usar Tikete y Factura. Tus datos siguen guardados en este dispositivo."
        LockReason.OFFLINE -> "Necesitamos conexión" to
            "Conéctate a internet para comprobar tu acceso. Sólo es necesario de vez en cuando."
        LockReason.NOT_CONFIGURED -> "Facturación no disponible" to
            "La facturación aún no está configurada. Contacta a soporte."
    }
    val configured = reason != LockReason.NOT_CONFIGURED
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(body, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            if (reason == LockReason.OFFLINE) {
                Button(enabled = !busy, onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Reintentar") }
            } else {
                Button(enabled = configured && !busy, onClick = onBuy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (reason == LockReason.SUBSCRIPTION_EXPIRED) "Renovar plan" else "Elegir plan mensual o anual")
                }
                OutlinedButton(enabled = configured && !busy, onClick = onRestore, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Restaurar compras") }
                TextButton(enabled = configured && !busy, onClick = onRetry, modifier = Modifier.padding(top = 4.dp)) { Text("Ya pagué, volver a comprobar") }
            }
            if (busy) CircularProgressIndicator(Modifier.padding(top = 18.dp))
            message?.let { Text(it, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        }
    }
}

/* ---------- Persistencia local ---------- */

private fun prefs(context: Context) = context.getSharedPreferences(ACCESS_PREFS, Context.MODE_PRIVATE)

/**
 * Hora "confiable" que no depende del reloj que el usuario puede cambiar:
 * - Con una hora de servidor de este mismo encendido se usa servidor + tiempo transcurrido (elapsedRealtime).
 * - Tras reiniciar el teléfono se usa la mayor entre el reloj y la última hora confiable, así que nunca retrocede.
 * - Una respuesta del servidor siempre corrige el valor (por si el reloj estaba adelantado).
 */
private fun trustedNow(context: Context, serverTime: Long = 0L): Long {
    val p = prefs(context)
    val elapsed = SystemClock.elapsedRealtime()
    if (serverTime > 0L) {
        p.edit {
            putLong(SERVER_TIME, serverTime)
            putLong(SERVER_ELAPSED, elapsed)
            putLong(LAST_TRUSTED_TIME, serverTime)
        }
        return serverTime
    }
    val storedServer = p.getLong(SERVER_TIME, 0L)
    val storedElapsed = p.getLong(SERVER_ELAPSED, -1L)
    val lastTrusted = p.getLong(LAST_TRUSTED_TIME, 0L)
    val value = if (storedServer > 0L && storedElapsed in 0L..elapsed) storedServer + (elapsed - storedElapsed)
    else maxOf(System.currentTimeMillis(), lastTrusted)
    val monotonic = maxOf(value, lastTrusted)
    if (monotonic != lastTrusted) p.edit { putLong(LAST_TRUSTED_TIME, monotonic) }
    return monotonic
}

private fun trialEnd(startedAt: Long): Long =
    if (startedAt <= 0L) 0L else startedAt + TimeUnit.DAYS.toMillis(BuildConfig.FREE_TRIAL_DAYS)

/** Guarda lo que dijo el servidor y devuelve hasta cuándo hay acceso. */
private fun saveCustomerInfo(context: Context, customerInfo: CustomerInfo): Long {
    val p = prefs(context)
    val now = trustedNow(context, customerInfo.requestDate.time)

    // La prueba sólo puede adelantarse, nunca reiniciarse.
    val serverStart = customerInfo.firstSeen.time
    val storedStart = p.getLong(TRIAL_STARTED_AT, 0L)
    val trialStart = if (storedStart > 0L) minOf(storedStart, serverStart) else serverStart

    val entitlement = customerInfo.entitlements.active[PREMIUM_ENTITLEMENT]
    val premiumUntil = when {
        entitlement == null -> 0L
        else -> entitlement.expirationDate?.time ?: Long.MAX_VALUE // null = compra de por vida
    }.takeIf { it > now } ?: 0L

    val hadPremium = p.getBoolean(HAD_PREMIUM, false) ||
        customerInfo.entitlements.all.containsKey(PREMIUM_ENTITLEMENT) ||
        customerInfo.allPurchasedProductIds.isNotEmpty()

    p.edit {
        putLong(TRIAL_STARTED_AT, trialStart)
        putLong(PREMIUM_VERIFIED_AT, if (premiumUntil > 0L) now else 0L)
        putLong(PREMIUM_VALID_UNTIL, premiumUntil)
        putBoolean(HAD_PREMIUM, hadPremium)
    }
    return maxOf(trialEnd(trialStart), premiumUntil)
}

/** Acceso permitido sin conexión, calculado sólo con datos ya verificados por el servidor. */
private fun storedAccessUntil(context: Context): Long {
    val p = prefs(context)
    val verifiedAt = p.getLong(PREMIUM_VERIFIED_AT, 0L)
    val validUntil = p.getLong(PREMIUM_VALID_UNTIL, 0L)
    val offlinePremium = if (verifiedAt > 0L && validUntil > 0L) minOf(validUntil, verifiedAt + PREMIUM_OFFLINE_GRACE) else 0L
    return maxOf(trialEnd(p.getLong(TRIAL_STARTED_AT, 0L)), offlinePremium)
}

private fun hasStoredTrialOrPremium(context: Context): Boolean {
    val p = prefs(context)
    return p.getLong(TRIAL_STARTED_AT, 0L) > 0L || p.getLong(PREMIUM_VERIFIED_AT, 0L) > 0L
}

private fun hadPremium(context: Context): Boolean = prefs(context).getBoolean(HAD_PREMIUM, false)
