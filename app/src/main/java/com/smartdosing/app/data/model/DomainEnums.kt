package com.smartdosing.app.data.model

enum class TankShape(val displayName: String, val apiValue: String) {
    CYLINDRICAL("Cylindrical", "cylindrical"),
    SQUARE("Square", "square");

    companion object {
        fun fromApi(raw: String?): TankShape? = when (raw?.trim()?.lowercase()) {
            "cylindrical", "cylinder", "round" -> CYLINDRICAL
            "square", "rectangular", "box" -> SQUARE
            else -> null
        }
    }
}

enum class LengthUnit(val symbol: String, val displayName: String) {
    CENTIMETERS("cm", "Centimetres (cm)"),
    METERS("m", "Metres (m)")
}

enum class WifiConnectionMethod(val displayName: String, val helperText: String) {
    ROUTER_MODE(
        "Router Mode",
        "ESP8266 connects to your Wi-Fi router; enter the ESP8266 router-assigned IP."
    ),
    ESP8266_HOTSPOT(
        "ESP8266 Hotspot Mode",
        "Phone connects directly to ESP8266 AP; default hotspot IP is typically 192.168.4.1."
    )
}

/**
 * Mandatory 8 device states from Section 5.
 */
enum class DeviceConnectionUiState(val displayLabel: String) {
    CONNECTING("CONNECTING"),
    CONNECTED("CONNECTED"),
    DISCONNECTED("DEVICE NOT CONNECTED"),
    AUTHENTICATION_FAILED("AUTHENTICATION FAILED"),
    DEVICE_ERROR("ACTUAL DEVICE ERROR"),
    CONFIGURATION_INCOMPLETE("CONFIGURATION REQUIRED"),
    DATA_INVALID("DATA INVALID"),
    DATA_STALE("DATA STALE")
}

enum class SyncStatus(val label: String, val description: String) {
    NOT_SYNCED("Not Synchronized", "Waiting to synchronize and verify with ESP8266."),
    SYNCHRONIZING("Synchronizing", "Sending update and performing read-back verification..."),
    SYNCHRONIZED("Verified & Synchronized", "Confirmed via ESP8266 read-back verification."),
    SYNC_FAILED("Synchronization Failed", "Device rejected update, timed out, or read-back differed.")
}

enum class PumpCalibrationStatus(val label: String) {
    UNCALIBRATED("Not Calibrated"),
    CALIBRATED("Calibrated (Verified)"),
    UNVERIFIED("Unverified")
}

enum class ErrorStatus(val label: String) {
    ACTIVE("Active"),
    RESOLVED("Resolved")
}

enum class ErrorSeverity(val label: String) {
    INFO("Info"),
    WARNING("Warning"),
    CRITICAL("Critical")
}

enum class NotificationCategory(val displayName: String) {
    MEDICINE_STOCK("Medicine Stock"),
    SENSOR_ERRORS("Sensor Errors"),
    PUMP_ERRORS("Pump Errors"),
    WATER_LEVEL("Water Level"),
    WIFI_CONNECTION("Wi-Fi / Network"),
    DEVICE_CONNECTION("Device Connection"),
    SETTINGS_SYNCHRONIZATION("Configuration Sync"),
    STORAGE_AND_SD_CARD("SD Card & Storage")
}

enum class LogSource(val label: String) {
    ESP8266_SD_CARD("ESP8266 SD Card"),
    ANDROID_CLIENT("Android App Event")
}

enum class LogCategory(val displayName: String) {
    SENSOR_MEASUREMENT("Measurement"),
    WATER_CALCULATION("Water Calc"),
    MEDICINE_CALCULATION("Medicine Calc"),
    PUMP_OPERATION("Pump Operation"),
    MEDICINE_STOCK_UPDATE("Refill / Stock"),
    SETTINGS_CHANGE("Config Change"),
    SYSTEM_STARTUP_RESTART("Device Boot / Restart"),
    WIFI_CONNECTION("Wi-Fi Event"),
    AUTHENTICATION("Authentication"),
    ERROR("Device Error"),
    SCHEDULING("Auto Schedule"),
    SYNCHRONIZATION("App Sync")
}

enum class LogResultStatus(val label: String) {
    SUCCESS("Success"),
    REJECTED("Rejected"),
    FAILED("Failed"),
    WARNING("Warning"),
    INFO("Info")
}

enum class ThemePreference(val label: String) {
    LIGHT("Light (Default)"),
    DARK("Dark"),
    SYSTEM("Follow System")
}

enum class StockAlertThreshold(val daysLimit: Int, val label: String) {
    EXHAUSTED(0, "Medicine Exhausted"),
    ONE_DAY(1, "1 Day Remaining"),
    TWO_DAYS(2, "2 Days Remaining"),
    THREE_DAYS(3, "3 Days Remaining"),
    FOUR_DAYS(4, "4 Days Remaining"),
    HEALTHY(Int.MAX_VALUE, "Stock Available")
}
