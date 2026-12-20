package com.smartdosing.app.data.model

import kotlin.math.max

data class InventoryPrediction(
    val averageDailyConsumptionMl: Double?,
    val estimatedDaysRemaining: Double?,
    val predictionAvailable: Boolean,
    val unavailableReason: String?,
    val alertThreshold: StockAlertThreshold,
    val alertMessage: String?
)

data class ConsumptionEntry(
    val timestampMs: Long,
    val amountMl: Double
)

object InventoryPredictor {

    private const val MILLIS_PER_DAY = 86_400_000.0

    /**
     * Computes recent average daily medicine consumption from confirmed pump dosing records.
     * Never invents a prediction if insufficient consumption history exists.
     */
    fun predictInventory(
        currentRemainingMl: Double,
        recentConsumptionEntries: List<ConsumptionEntry>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): InventoryPrediction {
        if (currentRemainingMl <= 0.0) {
            return InventoryPrediction(
                averageDailyConsumptionMl = computeAverageDaily(recentConsumptionEntries, nowEpochMs),
                estimatedDaysRemaining = 0.0,
                predictionAvailable = true,
                unavailableReason = null,
                alertThreshold = StockAlertThreshold.EXHAUSTED,
                alertMessage = "Medicine storage is empty. Automatic dosing is blocked until medicine is refilled."
            )
        }

        val avgDaily = computeAverageDaily(recentConsumptionEntries, nowEpochMs)
        if (avgDaily == null || avgDaily <= 0.0) {
            return InventoryPrediction(
                averageDailyConsumptionMl = null,
                estimatedDaysRemaining = null,
                predictionAvailable = false,
                unavailableReason = "Prediction unavailable: insufficient confirmed dosing history.",
                alertThreshold = StockAlertThreshold.HEALTHY,
                alertMessage = null
            )
        }

        val daysRemaining = currentRemainingMl / avgDaily
        val threshold = when {
            daysRemaining <= 0.0 -> StockAlertThreshold.EXHAUSTED
            daysRemaining <= 1.0 -> StockAlertThreshold.ONE_DAY
            daysRemaining <= 2.0 -> StockAlertThreshold.TWO_DAYS
            daysRemaining <= 3.0 -> StockAlertThreshold.THREE_DAYS
            daysRemaining <= 4.0 -> StockAlertThreshold.FOUR_DAYS
            else -> StockAlertThreshold.HEALTHY
        }

        val message = when (threshold) {
            StockAlertThreshold.EXHAUSTED ->
                "Medicine storage is empty. Automatic dosing is blocked until medicine is refilled."
            StockAlertThreshold.ONE_DAY ->
                "Medicine stock is critically low (~1 day remaining). Refill immediately."
            StockAlertThreshold.TWO_DAYS ->
                "Medicine stock may be exhausted in 2 days. Please refill the medicine container."
            StockAlertThreshold.THREE_DAYS ->
                "Medicine stock may be exhausted in 3 days. Please refill the medicine container."
            StockAlertThreshold.FOUR_DAYS ->
                "Medicine stock may be exhausted in 4 days. Plan a medicine refill soon."
            StockAlertThreshold.HEALTHY -> null
        }

        return InventoryPrediction(
            averageDailyConsumptionMl = avgDaily,
            estimatedDaysRemaining = daysRemaining,
            predictionAvailable = true,
            unavailableReason = null,
            alertThreshold = threshold,
            alertMessage = message
        )
    }

    private fun computeAverageDaily(
        entries: List<ConsumptionEntry>,
        nowEpochMs: Long
    ): Double? {
        val valid = entries.filter { it.amountMl > 0.0 }.sortedBy { it.timestampMs }
        if (valid.size < 2) return null

        val lookbackStart = nowEpochMs - (14L * 86_400_000L)
        val recent = valid.filter { it.timestampMs >= lookbackStart }.ifEmpty { valid }
        if (recent.size < 2) return null

        val totalConsumed = recent.sumOf { it.amountMl }
        val earliest = recent.first().timestampMs
        val spanMs = max(MILLIS_PER_DAY, (nowEpochMs - earliest).toDouble())
        val spanDays = spanMs / MILLIS_PER_DAY
        return totalConsumed / spanDays
    }
}
