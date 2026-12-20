package com.smartdosing.app.data.model

import java.util.regex.Pattern

data class ValidationResult(
    val isValid: Boolean,
    val errorMessage: String? = null
) {
    companion object {
        fun ok() = ValidationResult(true, null)
        fun error(message: String) = ValidationResult(false, message)
    }
}

object Validators {

    private val IPV4_OR_HOST_PATTERN = Pattern.compile("^[a-zA-Z0-9.-]{1,253}$")

    fun validateConnectionConfig(
        ipAddress: String,
        port: Int?,
        username: String,
        passwordChars: CharArray,
        requirePassword: Boolean
    ): ValidationResult {
        val trimmedIp = ipAddress.trim()
        if (trimmedIp.isEmpty()) {
            return ValidationResult.error("Enter the ESP8266 IP address.")
        }
        if (trimmedIp == "10.0.2.2") {
            return ValidationResult.error(
                "10.0.2.2 is the Android Emulator host loopback alias, not the ESP8266 IP. Enter the ESP8266's router-assigned IP or hotspot IP."
            )
        }
        if (!IPV4_OR_HOST_PATTERN.matcher(trimmedIp).matches()) {
            return ValidationResult.error("Enter a valid ESP8266 IPv4 address (e.g. 192.168.1.50 or 192.168.4.1).")
        }
        if (port == null || port !in 1..65535) {
            return ValidationResult.error("HTTP port must be between 1 and 65535 (default 80).")
        }
        if (username.isBlank()) {
            return ValidationResult.error("HTTP Basic Auth username is required.")
        }
        if (requirePassword && passwordChars.isEmpty()) {
            return ValidationResult.error("HTTP Basic Auth password is required.")
        }
        return ValidationResult.ok()
    }

    fun validateTankDimensions(
        shape: TankShape?,
        heightCm: Double?,
        radiusCm: Double?,
        sideLengthCm: Double?
    ): ValidationResult {
        if (shape == null) {
            return ValidationResult.error("Select a tank shape (Cylindrical or Square).")
        }
        if (heightCm == null || heightCm <= 0.0 || heightCm > 2000.0) {
            return ValidationResult.error("Internal tank height must be between 1 cm and 2000 cm.")
        }
        when (shape) {
            TankShape.CYLINDRICAL -> {
                if (radiusCm == null || radiusCm <= 0.0 || radiusCm > 1000.0) {
                    return ValidationResult.error("Internal tank radius must be between 1 cm and 1000 cm.")
                }
            }
            TankShape.SQUARE -> {
                if (sideLengthCm == null || sideLengthCm <= 0.0 || sideLengthCm > 2000.0) {
                    return ValidationResult.error("Internal tank side length must be between 1 cm and 2000 cm.")
                }
            }
        }
        return ValidationResult.ok()
    }

    fun validateSensorReferenceDistance(
        referenceDistanceCm: Double?,
        tankHeightCm: Double?
    ): ValidationResult {
        if (referenceDistanceCm == null || referenceDistanceCm <= 0.0) {
            return ValidationResult.error("Sensor-to-bottom reference distance must be greater than 0.")
        }
        if (tankHeightCm != null && tankHeightCm > 0.0 && referenceDistanceCm < tankHeightCm) {
            return ValidationResult.error(
                "Sensor reference distance (%.1f cm) cannot be smaller than tank height (%.1f cm).".format(
                    referenceDistanceCm,
                    tankHeightCm
                )
            )
        }
        if (referenceDistanceCm > 2500.0) {
            return ValidationResult.error("Sensor reference distance exceeds maximum supported range (2500 cm).")
        }
        return ValidationResult.ok()
    }

    fun validateMedicineSettings(
        dosageMlPerLiter: Double?,
        capacityMl: Double?,
        currentQuantityMl: Double?
    ): ValidationResult {
        if (dosageMlPerLiter == null || dosageMlPerLiter <= 0.0 || dosageMlPerLiter > 500.0) {
            return ValidationResult.error("Medicine dosage must be between 0.01 and 500 ml/L.")
        }
        if (capacityMl == null || capacityMl <= 0.0 || capacityMl > 1_000_000.0) {
            return ValidationResult.error("Medicine storage capacity must be greater than 0 ml.")
        }
        if (currentQuantityMl == null || currentQuantityMl < 0.0) {
            return ValidationResult.error("Current medicine quantity cannot be negative.")
        }
        if (currentQuantityMl > capacityMl) {
            return ValidationResult.error(
                "Current medicine quantity (%.0f ml) cannot exceed storage capacity (%.0f ml).".format(
                    currentQuantityMl,
                    capacityMl
                )
            )
        }
        return ValidationResult.ok()
    }

    fun validateRefill(
        existingMl: Double?,
        addedMl: Double?,
        capacityMl: Double?
    ): ValidationResult {
        if (addedMl == null || addedMl <= 0.0) {
            return ValidationResult.error("Refill quantity must be greater than 0 ml.")
        }
        if (existingMl != null && capacityMl != null && capacityMl > 0.0) {
            val updated = existingMl + addedMl
            if (updated > capacityMl) {
                return ValidationResult.error(
                    "Refill total (%.0f ml) exceeds configured capacity (%.0f ml).".format(updated, capacityMl)
                )
            }
        }
        return ValidationResult.ok()
    }

    fun validateCalibrationDuration(durationSeconds: Int?, maxAllowedSeconds: Int = 300): ValidationResult {
        if (durationSeconds == null || durationSeconds < 3 || durationSeconds > maxAllowedSeconds) {
            return ValidationResult.error("Pump test duration must be between 3 and $maxAllowedSeconds seconds.")
        }
        return ValidationResult.ok()
    }

    fun validateCalibrationMeasuredQuantity(measuredMl: Double?): ValidationResult {
        if (measuredMl == null || measuredMl <= 0.0 || measuredMl > 100_000.0) {
            return ValidationResult.error("Measured discharged medicine quantity must be greater than 0 ml.")
        }
        return ValidationResult.ok()
    }
}
