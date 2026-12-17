package com.tiketefactura.di

import android.content.Context
import androidx.room.Room
import com.tiketefactura.data.local.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    /** Preserves the last publicly shipped v5 database while introducing the v6 features. */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            listOf(
                "ALTER TABLE clientes ADD COLUMN deuda REAL NOT NULL DEFAULT 0",
                "ALTER TABLE documentos ADD COLUMN descuento REAL NOT NULL DEFAULT 0",
                "CREATE TABLE IF NOT EXISTS inventario_movimientos (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, productoId INTEGER NOT NULL, productoNombre TEXT NOT NULL, cantidad REAL NOT NULL, tipo TEXT NOT NULL, fecha TEXT NOT NULL)"
            ).forEach(db::execSQL)
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            listOf(
                "ALTER TABLE gastos ADD COLUMN metodo TEXT NOT NULL DEFAULT 'EFECTIVO'",
                "ALTER TABLE gastos ADD COLUMN cajaId INTEGER",
                "ALTER TABLE productos ADD COLUMN costo REAL NOT NULL DEFAULT 0",
                "ALTER TABLE productos ADD COLUMN stockMinimo REAL NOT NULL DEFAULT 5",
                "ALTER TABLE productos ADD COLUMN proveedor TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE empresa ADD COLUMN permitirSinStock INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE empresa ADD COLUMN formatoPapel TEXT NOT NULL DEFAULT 'A4'",
                "ALTER TABLE documentos ADD COLUMN impuestoPorcentaje REAL NOT NULL DEFAULT 0",
                "ALTER TABLE documentos ADD COLUMN firma TEXT",
                "ALTER TABLE documentos ADD COLUMN abonado REAL NOT NULL DEFAULT 0",
                "ALTER TABLE documentos ADD COLUMN efectivoRecibido REAL NOT NULL DEFAULT 0",
                "ALTER TABLE documentos ADD COLUMN costoTotal REAL NOT NULL DEFAULT 0",
                "ALTER TABLE documentos ADD COLUMN cajaId INTEGER",
                "ALTER TABLE documentos ADD COLUMN empresaSnapshot TEXT",
                "ALTER TABLE documentos ADD COLUMN motivoAnulacion TEXT",
                "ALTER TABLE documento_items ADD COLUMN productoId INTEGER",
                "ALTER TABLE documento_items ADD COLUMN costo REAL NOT NULL DEFAULT 0",
                "CREATE TABLE IF NOT EXISTS abonos (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, clienteId INTEGER NOT NULL, documentoId INTEGER, monto REAL NOT NULL, fecha TEXT NOT NULL, metodo TEXT NOT NULL, cajaId INTEGER)",
                "CREATE TABLE IF NOT EXISTS cajas (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, apertura TEXT NOT NULL, fondo REAL NOT NULL, cierre TEXT, contado REAL, esperado REAL)",
                "CREATE TABLE IF NOT EXISTS reembolsos (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, documentoId INTEGER NOT NULL, monto REAL NOT NULL, metodo TEXT NOT NULL, fecha TEXT NOT NULL, cajaId INTEGER, motivo TEXT NOT NULL)",
                "UPDATE documentos SET abonado = total WHERE estado = 'PAGADA'",
                "UPDATE documentos SET impuestoPorcentaje = CASE WHEN subtotal - descuento > 0 THEN ROUND(impuesto * 100.0 / (subtotal - descuento), 2) ELSE 0 END",
                // Old versions kept payments only in the aggregate client balance. Reconcile that
                // balance oldest-first without fabricating individual receipts or payment dates.
                "UPDATE documentos SET abonado = MIN(total, MAX(0, (SELECT COALESCE(SUM(d.total), 0) FROM documentos d WHERE d.clienteId = documentos.clienteId AND d.metodoPago = 'CRÉDITO') - (SELECT c.deuda FROM clientes c WHERE c.id = documentos.clienteId) - (SELECT COALESCE(SUM(p.total), 0) FROM documentos p WHERE p.clienteId = documentos.clienteId AND p.metodoPago = 'CRÉDITO' AND p.id < documentos.id))) WHERE metodoPago = 'CRÉDITO' AND clienteId IN (SELECT id FROM clientes) AND total >= 0",
                "UPDATE documentos SET estado = CASE WHEN abonado >= total THEN 'PAGADA' ELSE 'PENDIENTE' END WHERE metodoPago = 'CRÉDITO' AND clienteId IN (SELECT id FROM clientes) AND total >= 0"
            ).forEach(db::execSQL)
        }
    }
    /** Adds the selling unit while preserving all existing inventory as pieces. */
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE productos ADD COLUMN unidad TEXT NOT NULL DEFAULT 'PZA'")
            db.execSQL("ALTER TABLE documento_items ADD COLUMN unidad TEXT NOT NULL DEFAULT 'PZA'")
        }
    }
    /** Adds optional contact and emergency numbers to printed tickets. */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE empresa ADD COLUMN mostrarContactoTicket INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE empresa ADD COLUMN telefonoEmergencia TEXT")
            db.execSQL("ALTER TABLE empresa ADD COLUMN mostrarEmergenciaTicket INTEGER NOT NULL DEFAULT 0")
        }
    }
    /** Adds favorite products for the quick-sale screen. */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE productos ADD COLUMN favorito INTEGER NOT NULL DEFAULT 0")
        }
    }
    /** Distinguishes stock-controlled products from services. */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE productos ADD COLUMN tipo TEXT NOT NULL DEFAULT 'PRODUCTO'")
        }
    }
    /** Adds product images, suppliers, purchases, saved sales, quotes and partial returns. */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            listOf(
                "ALTER TABLE productos ADD COLUMN imagen TEXT",
                "CREATE TABLE IF NOT EXISTS devolucion_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, reembolsoId INTEGER NOT NULL, documentoItemId INTEGER NOT NULL, productoId INTEGER, productoNombre TEXT NOT NULL, cantidad REAL NOT NULL, subtotal REAL NOT NULL)",
                "CREATE TABLE IF NOT EXISTS proveedores (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, nombre TEXT NOT NULL, telefono TEXT, correo TEXT, notas TEXT)",
                "CREATE TABLE IF NOT EXISTS compras (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, proveedorId INTEGER, proveedorNombre TEXT NOT NULL, fecha TEXT NOT NULL, total REAL NOT NULL, metodo TEXT NOT NULL, notas TEXT NOT NULL, gastoId INTEGER)",
                "CREATE TABLE IF NOT EXISTS compra_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, compraId INTEGER NOT NULL, productoId INTEGER NOT NULL, productoNombre TEXT NOT NULL, cantidad REAL NOT NULL, costo REAL NOT NULL, subtotal REAL NOT NULL)",
                "CREATE TABLE IF NOT EXISTS cotizaciones (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, numero TEXT NOT NULL, fecha TEXT NOT NULL, clienteNombre TEXT NOT NULL, clienteId INTEGER, itemsJson TEXT NOT NULL, descuento REAL NOT NULL, impuestoPorcentaje REAL NOT NULL, total REAL NOT NULL, tipo TEXT NOT NULL, estado TEXT NOT NULL)"
            ).forEach(db::execSQL)
        }
    }
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(context, AppDatabase::class.java, "tikete_v2.db")
            .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
            .build()
    }

    @Provides
    fun provideProductoDao(db: AppDatabase): ProductoDao = db.productoDao()

    @Provides
    fun provideEmpresaDao(db: AppDatabase): EmpresaDao = db.empresaDao()

    @Provides
    fun provideDocumentoDao(db: AppDatabase): DocumentoDao = db.documentoDao()

    @Provides
    fun provideCategoriaDao(db: AppDatabase): CategoriaDao = db.categoriaDao()

    @Provides
    fun provideClienteDao(db: AppDatabase): ClienteDao = db.clienteDao()

    @Provides
    fun provideGastoDao(db: AppDatabase): GastoDao = db.gastoDao()

    @Provides
    fun provideInventarioDao(db: AppDatabase): InventarioDao = db.inventarioDao()
}
