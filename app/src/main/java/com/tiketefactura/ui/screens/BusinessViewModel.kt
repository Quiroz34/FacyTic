package com.tiketefactura.ui.screens

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tiketefactura.data.*
import com.tiketefactura.data.local.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import org.json.JSONArray

data class CartItem(val producto: Producto, val cantidad: Double)

@HiltViewModel
class MainViewModel @Inject constructor(val repository: BusinessRepository) : ViewModel() {
    val db = repository.db
    val productos = db.productoDao().getAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val clientes = db.clienteDao().getAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categorias = db.categoriaDao().getAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val documentos = db.documentoDao().getAllWithItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val empresa = db.empresaDao().get().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val gastos = db.gastoDao().getAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val movimientos = db.inventarioDao().getRecientes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val abonos = db.operacionesDao().abonos().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val reembolsos = db.operacionesDao().reembolsos().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val cajas = db.operacionesDao().cajas().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var cart by mutableStateOf<List<CartItem>>(emptyList()); private set
    var receipt by mutableStateOf<DocumentoConItems?>(null)
    var paymentReceipt by mutableStateOf<Pair<Cliente, List<Abono>>?>(null)
    private var loadedSavedSaleId: Int? = null
    var ready by mutableStateOf(false); private set
    var startupError by mutableStateOf<String?>(null); private set
    init { load() }
    fun load() {
        startupError = null
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            try {
                withContext(Dispatchers.IO) { db.openHelper.writableDatabase }
                delay((900 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
                ready = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { startupError = "No fue posible abrir los datos. Se conservaron sin borrarlos. ${e.message.orEmpty()}" }
        }
    }
    fun action(success: String = "Guardado", after: () -> Unit = {}, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { block() }; after(); message = success }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "No se pudo completar la operación" }
            finally { busy = false }
        }
    }
    fun add(p: Producto) {
        val step = if (p.unidad == BusinessRepository.UNIT_PIECE) 1.0 else 0.1
        val current = cart.find { it.producto.id == p.id }?.cantidad ?: 0.0
        quantity(p, BusinessRules.quantity(current + step))
    }
    fun quantity(p: Producto, qty: Double) {
        if (!qty.isFinite() || qty < 0) { message = "Cantidad inválida"; return }
        val clean = BusinessRules.quantity(qty)
        val fresh = productos.value.find { it.id == p.id } ?: p
        if (fresh.unidad == BusinessRepository.UNIT_PIECE && clean != kotlin.math.floor(clean)) { message = "${p.nombre} se vende por piezas completas"; return }
        if (fresh.tipo != BusinessRepository.TYPE_SERVICE && empresa.value?.permitirSinStock != true && clean > fresh.stock) { message = "Stock insuficiente: ${p.nombre}"; return }
        cart = cart.filter { it.producto.id != p.id } + if (clean > 0) listOf(CartItem(fresh, clean)) else emptyList()
    }
    fun clear() { cart = emptyList(); loadedSavedSaleId = null }
    fun repeatSale(full: DocumentoConItems) {
        val current = productos.value.associateBy { it.id }
        val restored = full.items.mapNotNull { line -> line.productoId?.let(current::get)?.let { CartItem(it, line.cantidad) } }
        if (restored.size != full.items.size) { error = "Uno o más conceptos ya no existen en el catálogo"; return }
        cart = restored
        loadedSavedSaleId = null
        message = "Venta anterior cargada. Revisa cantidades y precios actuales."
    }
    fun loadSavedSale(saved: Cotizacion) {
        val current = productos.value.associateBy { it.id }
        val array = runCatching { JSONArray(saved.itemsJson) }.getOrElse { error = "No se pudo leer la venta guardada"; return }
        val restored = buildList {
            for (i in 0 until array.length()) {
                val row = array.getJSONObject(i); val product = current[row.getInt("productId")] ?: continue
                add(CartItem(product, row.getDouble("quantity")))
            }
        }
        if (restored.size != array.length()) { error = "Uno o más productos guardados ya no existen"; return }
        cart = restored
        loadedSavedSaleId = saved.id
        message = "${saved.tipo.lowercase().replaceFirstChar { it.uppercase() }} cargada en Nueva venta"
    }
    fun refreshCart(products: List<Producto>) {
        if (busy || cart.isEmpty()) return
        cart = cart.map { item -> products.find { it.id == item.producto.id }?.let { item.copy(producto = it) } ?: item }
    }
    fun sale(client: String, clientId: Int?, type: String, method: String, discount: Double, tax: Boolean, cash: Double, signature: String?, after: () -> Unit) {
        val lines = cart.map { SaleLine(it.producto.id, it.cantidad) }
        val savedSaleId = loadedSavedSaleId
        var saved: DocumentoConItems? = null
        action("Venta guardada", after = { receipt = saved; clear(); after() }) {
            saved = repository.sale(lines, client, clientId, type, method, discount, tax, cash, signature)
            savedSaleId?.let { id -> db.cotizacionDao().getAll().first().find { it.id == id }?.let { db.cotizacionDao().update(it.copy(estado = "CONVERTIDA")) } }
        }
    }
}
