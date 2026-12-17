package com.tiketefactura.util

import androidx.core.content.edit

import android.app.Activity
import android.content.Context
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Solicita una reseña en un momento positivo sin interrumpir las ventas.
 * Google Play decide finalmente si muestra o no su diálogo.
 */
object InAppReview {
    private const val PREFERENCES = "in_app_review"
    private const val SUCCESSFUL_SALES = "successful_sales"
    private const val LAST_ATTEMPT_AT = "last_attempt_at"
    private const val ATTEMPTS = "attempts"
    private const val SALES_BEFORE_FIRST_ATTEMPT = 5
    private const val MAX_ATTEMPTS = 3
    private const val ATTEMPT_INTERVAL_MS = 10L * 24L * 60L * 60L * 1_000L

    fun afterSuccessfulSale(activity: Activity) {
        val preferences = activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val sales = preferences.getInt(SUCCESSFUL_SALES, 0) + 1
        preferences.edit { putInt(SUCCESSFUL_SALES, sales) }

        val attempts = preferences.getInt(ATTEMPTS, 0)
        val lastAttemptAt = preferences.getLong(LAST_ATTEMPT_AT, 0L)
        val now = System.currentTimeMillis()
        val intervalCompleted = lastAttemptAt == 0L || now - lastAttemptAt >= ATTEMPT_INTERVAL_MS
        if (sales < SALES_BEFORE_FIRST_ATTEMPT || attempts >= MAX_ATTEMPTS || !intervalCompleted) return

        // Se registra antes de llamar a Play para evitar solicitudes repetidas si el servicio falla.
        preferences.edit {
            putInt(SUCCESSFUL_SALES, 0)
            putInt(ATTEMPTS, attempts + 1)
            putLong(LAST_ATTEMPT_AT, now)
        }

        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            if (request.isSuccessful) {
                manager.launchReviewFlow(activity, request.result)
            }
        }
    }
}
