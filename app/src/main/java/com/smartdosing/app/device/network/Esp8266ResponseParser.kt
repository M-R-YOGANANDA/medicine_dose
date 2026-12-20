package com.smartdosing.app.device.network

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.LogResultStatus
import com.smartdosing.app.data.model.TankShape
import java.security.MessageDigest

/**
 * Strictly parses ESP8266 HTTP JSON responses without fabricating missing numbers or
 * converting absent sensor readings to 0.0.
 *
 * Rejects non-JSON responses (such as HTML pages from unrelated LAN devices) and
 * rejects status payloads that fail to identify an ESP8266 dosing controller.
 */
object Esp8266ResponseParser {

    fun parseStatus(rawBody: String, nowMs: Long): Esp8266CallResult<EspStatusPayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/status did not return a valid JSON object.")

        // Verify device identity (Section 5: "The response identifies the expected device")
        val deviceId = obj.stringOrNull("deviceId", "device", "deviceName", "id", "chipId")
        val hasDosingIdentity = deviceId != null && (
            deviceId.contains("esp", ignoreCase = true) ||
                deviceId.contains("dose", ignoreCase = true) ||
                deviceId.contains("dosing", ignoreCase = true) ||
                deviceId.contains("nodemcu", ignoreCase = true) ||
                obj.hasAny("waterLevelCm", "water_cm", "waterVolumeLiters", "water_liters", "distanceCm", "distance_cm", "pumpStatus", "pumpRunning")
            )

        if (!hasDosingIdentity) {
            return Esp8266CallResult.InvalidResponse(
                "Response from /api/status does not identify a Smart Medicine Dosing ESP8266 device."
            )
        }

        // Validate minimum status structure (at least device identity + pump or sensor or auto field)
        if (!obj.hasAny("pumpRunning", "pumpOn", "pumpStatus", "autoDosing", "autoEnabled", "waterVolumeLiters", "water_liters", "distanceCm", "distance_cm", "sensorConnected")) {
            return Esp8266CallResult.InvalidResponse(
                "ESP8266 /api/status response is missing required operational status fields."
            )
        }

        return Esp8266CallResult.Success(
            data = EspStatusPayload(
                deviceId = deviceId,
                firmwareVersion = obj.stringOrNull("firmwareVersion", "firmware", "fwVersion", "version"),
                uptimeSeconds = obj.longOrNull("uptimeSeconds", "uptimeSec", "uptime"),
                waterLevelCm = obj.doubleOrNull("waterLevelCm", "waterDepthCm", "water_cm", "depthCm"),
                waterVolumeLiters = obj.doubleOrNull("waterVolumeLiters", "waterLiters", "water_liters", "waterQuantityL"),
                rawDistanceCm = obj.doubleOrNull("rawDistanceCm", "distanceCm", "distance_cm", "ultrasonicCm"),
                tankCapacityLiters = obj.doubleOrNull("tankCapacityLiters", "capacityLiters", "tankCapacityL"),
                sensorConnected = obj.boolOrNull("sensorConnected", "ultrasonicConnected", "sensorOk"),
                sensorValid = obj.boolOrNull("sensorValid", "readingValid", "validReading"),
                medicineRemainingMl = obj.doubleOrNull("medicineRemainingMl", "medicineMl", "remainingMedicineMl", "medicine_ml"),
                medicineCapacityMl = obj.doubleOrNull("medicineCapacityMl", "medCapacityMl"),
                dosageMlPerLiter = obj.doubleOrNull("dosageMlPerLiter", "dosage", "dosageMlL"),
                pumpRunning = obj.boolOrNull("pumpRunning", "pumpOn", "pumpActive") ?: obj.pumpStatusBool(),
                autoDosingEnabled = obj.boolOrNull("autoDosingEnabled", "autoDosing", "autoEnabled", "auto"),
                pumpCalibrated = obj.boolOrNull("pumpCalibrated", "calibrated"),
                flowRateMlPerSec = obj.doubleOrNull("flowRateMlPerSec", "flowRate", "pumpFlowRate"),
                sdCardAvailable = obj.boolOrNull("sdCardAvailable", "sdCardMounted", "sdOk"),
                wifiMode = obj.stringOrNull("wifiMode", "mode"),
                ipAddress = obj.stringOrNull("ipAddress", "ip"),
                rssiDbm = obj.intOrNull("rssiDbm", "rssi"),
                activeErrorCode = obj.stringOrNull("errorCode", "activeErrorCode", "errCode"),
                activeErrorMessage = obj.stringOrNull("error", "errorMessage", "activeError", "errMsg"),
                lastMeasurementEpochMs = obj.epochMsOrNull("lastMeasurementMs", "lastMeasurementEpochMs"),
                lastDosingEpochMs = obj.epochMsOrNull("lastDosingMs", "lastDosingEpochMs"),
                nextMeasurementEpochMs = obj.epochMsOrNull("nextMeasurementMs", "nextMeasurementEpochMs"),
                receivedAtEpochMs = nowMs
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parseMeasurement(rawBody: String, nowMs: Long): Esp8266CallResult<EspMeasurementPayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/measure returned invalid JSON.")

        val validFlag = obj.boolOrNull("valid", "isValid", "sensorValid") ?: false
        val sensorConn = obj.boolOrNull("sensorConnected", "connected") ?: validFlag
        val distance = obj.doubleOrNull("distanceCm", "rawDistanceCm", "distance_cm", "ultrasonicCm")
        val depth = obj.doubleOrNull("waterDepthCm", "waterLevelCm", "depthCm")
        val volume = obj.doubleOrNull("waterVolumeLiters", "waterLiters", "volumeLiters")

        if (validFlag && distance == null) {
            return Esp8266CallResult.InvalidResponse("ESP8266 /api/measure reported valid=true without a distance reading.")
        }

        return Esp8266CallResult.Success(
            data = EspMeasurementPayload(
                rawDistanceCm = distance,
                waterDepthCm = depth,
                waterVolumeLiters = volume,
                sensorConnected = sensorConn,
                valid = validFlag,
                errorCode = obj.stringOrNull("errorCode", "errCode"),
                errorMessage = obj.stringOrNull("error", "errorMessage", "message"),
                measuredAtEpochMs = obj.epochMsOrNull("measuredAtMs", "timestamp") ?: nowMs
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parseReference(rawBody: String, nowMs: Long): Esp8266CallResult<EspReferencePayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/reference returned invalid JSON.")

        val dist = obj.doubleOrNull("referenceDistanceCm", "referenceCm", "distanceCm", "distance_cm")
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/reference did not return a reference distance value.")

        val valid = obj.boolOrNull("valid", "success", "ok") ?: (dist > 0.0)
        return Esp8266CallResult.Success(
            data = EspReferencePayload(
                referenceDistanceCm = dist,
                valid = valid,
                message = obj.stringOrNull("message", "error")
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parseTankConfig(rawBody: String, nowMs: Long): Esp8266CallResult<EspTankConfigPayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/tank returned invalid JSON.")

        val shape = TankShape.fromApi(obj.stringOrNull("shape", "tankShape"))
        val height = obj.doubleOrNull("heightCm", "tankHeightCm", "height")
        val radius = obj.doubleOrNull("radiusCm", "tankRadiusCm", "radius")
        val side = obj.doubleOrNull("sideLengthCm", "sideCm", "tankSideLengthCm", "side")
        val refDist = obj.doubleOrNull("referenceDistanceCm", "sensorReferenceCm", "referenceCm", "refDistanceCm")
        val cap = obj.doubleOrNull("capacityLiters", "tankCapacityLiters", "capacityL")
        val refVerified = obj.boolOrNull("referenceVerified", "verified") ?: (refDist != null && refDist > 0.0)

        return Esp8266CallResult.Success(
            data = EspTankConfigPayload(
                tankShape = shape,
                heightCm = height,
                radiusCm = radius,
                sideLengthCm = side,
                referenceDistanceCm = refDist,
                capacityLiters = cap,
                referenceVerified = refVerified
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parseMedicineConfig(rawBody: String, nowMs: Long): Esp8266CallResult<EspMedicineConfigPayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/medicine returned invalid JSON.")

        return Esp8266CallResult.Success(
            data = EspMedicineConfigPayload(
                dosageMlPerLiter = obj.doubleOrNull("dosageMlPerLiter", "dosage", "dosageMlL"),
                capacityMl = obj.doubleOrNull("capacityMl", "medicineCapacityMl", "storageCapacityMl"),
                remainingMl = obj.doubleOrNull("remainingMl", "currentMedicineMl", "medicineRemainingMl", "currentQuantityMl"),
                totalConsumedMl = obj.doubleOrNull("totalConsumedMl", "consumedMl")
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parsePumpTest(rawBody: String, nowMs: Long): Esp8266CallResult<EspPumpTestPayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/pump-test returned invalid JSON.")

        val flow = obj.doubleOrNull("flowRateMlPerSec", "flowRate", "pumpFlowRate")
        val calibrated = obj.boolOrNull("calibrated", "pumpCalibrated") ?: (flow != null && flow > 0.0)
        return Esp8266CallResult.Success(
            data = EspPumpTestPayload(
                isRunning = obj.boolOrNull("running", "isRunning", "pumpRunning") ?: false,
                lastTestDurationSec = obj.intOrNull("durationSec", "testDurationSeconds", "duration"),
                calibrated = calibrated,
                flowRateMlPerSec = flow,
                message = obj.stringOrNull("message", "status")
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parseAutoDosing(rawBody: String, nowMs: Long): Esp8266CallResult<EspAutoDosingPayload> {
        val obj = parseJsonObject(rawBody)
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/auto returned invalid JSON.")

        val enabled = obj.boolOrNull("enabled", "autoEnabled", "autoDosing", "auto")
            ?: return Esp8266CallResult.InvalidResponse("ESP8266 /api/auto did not include enabled flag.")

        return Esp8266CallResult.Success(
            data = EspAutoDosingPayload(
                enabled = enabled,
                intervalMinutes = obj.intOrNull("intervalMinutes", "measurementIntervalMin", "intervalMin"),
                lastDosingEpochMs = obj.epochMsOrNull("lastDosingMs", "lastDosingEpochMs"),
                nextScheduledEpochMs = obj.epochMsOrNull("nextScheduledMs", "nextMeasurementMs"),
                message = obj.stringOrNull("message", "status")
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun parseLogs(rawBody: String, nowMs: Long): Esp8266CallResult<EspLogsBatchPayload> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) {
            return Esp8266CallResult.Success(
                data = EspLogsBatchPayload(emptyList(), firmwareProvidesStableIds = false, paginationSupported = false),
                receivedAtEpochMs = nowMs
            )
        }

        // Reject HTML responses
        if (trimmed.startsWith("<")) {
            return Esp8266CallResult.InvalidResponse("ESP8266 /api/logs returned HTML instead of JSON or log records.")
        }

        // Case 1: JSON object { "logs": [...] } or direct JSON array [...]
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return try {
                val root = JsonParser.parseString(trimmed)
                var hasStableIds = true
                var hasPagination = false
                val array = when {
                    root.isJsonArray -> root.asJsonArray
                    root.isJsonObject -> {
                        val rootObj = root.asJsonObject
                        hasPagination = rootObj.hasAny("nextCursor", "offset", "page", "hasMore", "total")
                        rootObj.getAsJsonArray("logs")
                            ?: rootObj.getAsJsonArray("records")
                            ?: rootObj.getAsJsonArray("entries")
                            ?: return Esp8266CallResult.InvalidResponse("JSON object from /api/logs missing 'logs' array.")
                    }
                    else -> return Esp8266CallResult.InvalidResponse("Unexpected JSON format from /api/logs.")
                }

                val list = mutableListOf<EspLogEntryPayload>()
                for (elem in array) {
                    if (!elem.isJsonObject) continue
                    val o = elem.asJsonObject
                    val explicitId = o.stringOrNull("id", "logId", "deviceLogId")
                    if (explicitId == null) hasStableIds = false
                    val ts = o.epochMsOrNull("timestampMs", "timestamp", "time") ?: nowMs
                    val type = o.stringOrNull("operation", "event", "type", "operationType") ?: "Device Event"
                    val values = o.stringOrNull("values", "details", "relevantValues", "data") ?: ""
                    val result = o.stringOrNull("result", "message", "summary", "resultSummary") ?: ""
                    val errCode = o.stringOrNull("errorCode", "errCode")
                    val status = mapLogStatus(o.stringOrNull("status", "level"))
                    val category = mapLogCategory(o.stringOrNull("category", "eventType") ?: type, errCode)
                    val stableId = explicitId ?: sha1Key("JSON|$ts|$type|$values|$result|$errCode")

                    list += EspLogEntryPayload(
                        deviceLogId = stableId,
                        timestampEpochMs = ts,
                        category = category,
                        operationType = type,
                        relevantValues = values,
                        resultSummary = result,
                        status = status,
                        errorCode = errCode
                    )
                }

                Esp8266CallResult.Success(
                    data = EspLogsBatchPayload(
                        entries = list,
                        firmwareProvidesStableIds = hasStableIds && list.isNotEmpty(),
                        paginationSupported = hasPagination
                    ),
                    receivedAtEpochMs = nowMs
                )
            } catch (e: Exception) {
                Esp8266CallResult.InvalidResponse("Failed parsing /api/logs JSON: ${e.message}")
            }
        }

        // Case 2: Plain-text/CSV SD card dump lines
        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val entries = lines.mapIndexed { idx, line ->
            val parts = line.split(",", "|").map { it.trim() }
            val ts = parts.firstOrNull()?.toLongOrNull()?.let { if (it < 10_000_000_000L) it * 1000L else it }
                ?: (nowMs - (lines.size - idx) * 1000L)
            val op = parts.getOrNull(1) ?: "SD Log Entry"
            val values = parts.getOrNull(2) ?: line
            val result = parts.getOrNull(3) ?: "Recorded on ESP8266 SD card"
            val status = mapLogStatus(parts.getOrNull(4))
            val errCode = parts.getOrNull(5)?.takeIf { it.isNotBlank() }
            EspLogEntryPayload(
                deviceLogId = sha1Key("LINE|$line"),
                timestampEpochMs = ts,
                category = mapLogCategory(op, errCode),
                operationType = op,
                relevantValues = values,
                resultSummary = result,
                status = status,
                errorCode = errCode
            )
        }
        return Esp8266CallResult.Success(
            data = EspLogsBatchPayload(
                entries = entries,
                firmwareProvidesStableIds = false,
                paginationSupported = false
            ),
            receivedAtEpochMs = nowMs
        )
    }

    fun extractErrorDetail(rawBody: String?): Pair<String?, String?> {
        if (rawBody.isNullOrBlank()) return null to null
        val obj = parseJsonObject(rawBody) ?: return null to rawBody.take(160)
        return obj.stringOrNull("errorCode", "code") to obj.stringOrNull("error", "message", "detail")
    }

    private fun parseJsonObject(rawBody: String): JsonObject? {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith("{")) return null
        return try {
            val elem = JsonParser.parseString(trimmed)
            if (elem.isJsonObject) elem.asJsonObject else null
        } catch (_: Exception) {
            null
        }
    }

    private fun JsonObject.hasAny(vararg keys: String): Boolean = keys.any { has(it) }

    private fun JsonObject.stringOrNull(vararg keys: String): String? {
        for (k in keys) {
            val el: JsonElement = get(k) ?: continue
            if (!el.isJsonNull && el.isJsonPrimitive) {
                val s = el.asString.trim()
                if (s.isNotEmpty()) return s
            }
        }
        return null
    }

    private fun JsonObject.doubleOrNull(vararg keys: String): Double? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull && el.isJsonPrimitive) {
                val prim = el.asJsonPrimitive
                val d = when {
                    prim.isNumber -> prim.asDouble
                    prim.isString -> prim.asString.trim().toDoubleOrNull()
                    else -> null
                }
                if (d != null && !d.isNaN() && !d.isInfinite()) return d
            }
        }
        return null
    }

    private fun JsonObject.intOrNull(vararg keys: String): Int? = doubleOrNull(*keys)?.toInt()

    private fun JsonObject.longOrNull(vararg keys: String): Long? = doubleOrNull(*keys)?.toLong()

    private fun JsonObject.epochMsOrNull(vararg keys: String): Long? {
        val raw = longOrNull(*keys) ?: return null
        if (raw <= 0L) return null
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }

    private fun JsonObject.boolOrNull(vararg keys: String): Boolean? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull && el.isJsonPrimitive) {
                val prim = el.asJsonPrimitive
                if (prim.isBoolean) return prim.asBoolean
                if (prim.isNumber) return prim.asInt != 0
                if (prim.isString) {
                    return when (prim.asString.trim().lowercase()) {
                        "true", "1", "yes", "on", "ok", "connected", "enabled" -> true
                        "false", "0", "no", "off", "disconnected", "disabled" -> false
                        else -> null
                    }
                }
            }
        }
        return null
    }

    private fun JsonObject.pumpStatusBool(): Boolean? {
        val s = stringOrNull("pumpStatus") ?: return null
        return when (s.lowercase()) {
            "on", "running", "active", "true" -> true
            "off", "idle", "stopped", "false" -> false
            else -> null
        }
    }

    private fun mapLogStatus(raw: String?): LogResultStatus = when (raw?.trim()?.lowercase()) {
        "ok", "success", "done", "completed" -> LogResultStatus.SUCCESS
        "warn", "warning" -> LogResultStatus.WARNING
        "reject", "rejected", "blocked" -> LogResultStatus.REJECTED
        "err", "error", "fail", "failed" -> LogResultStatus.FAILED
        else -> LogResultStatus.INFO
    }

    private fun mapLogCategory(raw: String, errCode: String?): LogCategory {
        if (!errCode.isNullOrBlank()) return LogCategory.ERROR
        val v = raw.lowercase()
        return when {
            "pump" in v || "dos" in v -> LogCategory.PUMP_OPERATION
            "refill" in v || "stock" in v -> LogCategory.MEDICINE_STOCK_UPDATE
            "meas" in v || "sensor" in v || "ultra" in v -> LogCategory.SENSOR_MEASUREMENT
            "water" in v || "vol" in v -> LogCategory.WATER_CALCULATION
            "boot" in v || "start" in v || "restart" in v -> LogCategory.SYSTEM_STARTUP_RESTART
            "wifi" in v || "ap" in v -> LogCategory.WIFI_CONNECTION
            "auth" in v -> LogCategory.AUTHENTICATION
            "tank" in v || "config" in v || "setting" in v || "cal" in v -> LogCategory.SETTINGS_CHANGE
            "auto" in v || "sched" in v -> LogCategory.SCHEDULING
            "err" in v || "fail" in v -> LogCategory.ERROR
            else -> LogCategory.MEDICINE_CALCULATION
        }
    }

    private fun sha1Key(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return "SD-" + digest.take(10).joinToString("") { "%02x".format(it) }
    }
}
