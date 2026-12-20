package com.smartdosing.app

import com.smartdosing.app.data.model.ConsumptionEntry
import com.smartdosing.app.data.model.DosingCalculator
import com.smartdosing.app.data.model.InventoryPredictor
import com.smartdosing.app.data.model.StockAlertThreshold
import com.smartdosing.app.data.model.Validators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidatorsAndPredictorTest {

    @Test
    fun refillCannotExceedConfiguredStorageCapacity() {
        val invalidRefill = Validators.validateRefill(
            existingMl = 6000.0,
            addedMl = 5000.0,
            capacityMl = 10000.0
        )
        assertFalse(invalidRefill.isValid)

        val validRefill = Validators.validateRefill(
            existingMl = 2000.0,
            addedMl = 5000.0,
            capacityMl = 10000.0
        )
        assertTrue(validRefill.isValid)
    }

    @Test
    fun flowRateCalculationFollowsMeasuredOverDuration() {
        val flow = DosingCalculator.calculateFlowRate(measuredMedicineMl = 100.0, testDurationSeconds = 30)
        assertEquals(3.333, flow, 0.01)
    }

    @Test
    fun medicineSettingsValidateBounds() {
        assertTrue(Validators.validateMedicineSettings(10.0, 10000.0, 5000.0).isValid)
        assertFalse(Validators.validateMedicineSettings(10.0, 10000.0, 12000.0).isValid)
        assertFalse(Validators.validateMedicineSettings(0.0, 10000.0, 1000.0).isValid)
    }

    @Test
    fun inventoryPredictorDoesNotInventPredictionWithoutHistory() {
        val pred = InventoryPredictor.predictInventory(
            currentRemainingMl = 5000.0,
            recentConsumptionEntries = listOf(ConsumptionEntry(System.currentTimeMillis() - 3600_000L, 500.0))
        )
        assertFalse(pred.predictionAvailable)
        assertNull(pred.estimatedDaysRemaining)
        assertEquals(StockAlertThreshold.HEALTHY, pred.alertThreshold)
    }
}
