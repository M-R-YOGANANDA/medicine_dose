package com.smartdosing.app.device.repository

import com.google.gson.Gson
import com.smartdosing.app.device.network.CalibrationSaveRequest
import com.smartdosing.app.device.network.Esp8266ApiService
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.network.Esp8266ConnectionEndpoint
import com.smartdosing.app.device.network.Esp8266ResponseParser
import com.smartdosing.app.device.network.EspAutoDosingPayload
import com.smartdosing.app.device.network.EspLogsBatchPayload
import com.smartdosing.app.device.network.EspMeasurementPayload
import com.smartdosing.app.device.network.EspMedicineConfigPayload
import com.smartdosing.app.device.network.EspPumpTestPayload
import com.smartdosing.app.device.network.EspReferencePayload
import com.smartdosing.app.device.network.EspStatusPayload
import com.smartdosing.app.device.network.EspTankConfigPayload
import com.smartdosing.app.device.network.MedicineUpdateRequest
import com.smartdosing.app.device.network.NetworkFailureType
import com.smartdosing.app.device.network.TankUpdateRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

interface Esp8266Repository {
    suspend fun fetchStatus(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspStatusPayload>
    suspend fun triggerWaterMeasurement(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspMeasurementPayload>
    suspend fun measureReferenceDistance(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspReferencePayload>
    suspend fun fetchLogs(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspLogsBatchPayload>

    suspend fun getTankConfig(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspTankConfigPayload>
    suspend fun updateTankConfig(
        endpoint: Esp8266ConnectionEndpoint,
        request: TankUpdateRequest
    ): Esp8266CallResult<EspTankConfigPayload>

    suspend fun getMedicineConfig(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspMedicineConfigPayload>
    suspend fun updateMedicineConfig(
        endpoint: Esp8266ConnectionEndpoint,
        request: MedicineUpdateRequest
    ): Esp8266CallResult<EspMedicineConfigPayload>

    suspend fun postRefill(
        endpoint: Esp8266ConnectionEndpoint,
        addedQuantityMl: Double
    ): Esp8266CallResult<EspMedicineConfigPayload>

    suspend fun getPumpTestStatus(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspPumpTestPayload>
    suspend fun triggerPumpTest(
        endpoint: Esp8266ConnectionEndpoint,
        durationSeconds: Int
    ): Esp8266CallResult<EspPumpTestPayload>

    suspend fun savePumpCalibration(
        endpoint: Esp8266ConnectionEndpoint,
        request: CalibrationSaveRequest
    ): Esp8266CallResult<EspPumpTestPayload>

    suspend fun getAutoDosing(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspAutoDosingPayload>
    suspend fun updateAutoDosing(
        endpoint: Esp8266ConnectionEndpoint,
        enabled: Boolean,
        intervalMinutes: Int?
    ): Esp8266CallResult<EspAutoDosingPayload>
}

class RealEsp8266Repository(
    private val gson: Gson = Gson()
) : Esp8266Repository {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun buildService(
        endpoint: Esp8266ConnectionEndpoint,
        readTimeoutSeconds: Long = 8L
    ): Esp8266ApiService {
        val authHeader = Credentials.basic(endpoint.username.trim(), String(endpoint.passwordChars))
        val authInterceptor = Interceptor { chain ->
            val req = chain.request().newBuilder()
                .header("Authorization", authHeader)
                .header("Accept", "application/json")
                .build()
            chain.proceed(req)
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .addInterceptor(authInterceptor)
            .build()

        return Retrofit.Builder()
            .baseUrl(endpoint.baseUrl())
            .client(client)
            .build()
            .create(Esp8266ApiService::class.java)
    }

    override suspend fun fetchStatus(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspStatusPayload> =
        executeAndParse(endpoint) { service, now ->
            val resp = service.getStatus()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseStatus(body, now) }
        }

    override suspend fun triggerWaterMeasurement(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspMeasurementPayload> =
        executeAndParse(endpoint, readTimeoutSeconds = 12L) { service, now ->
            val resp = service.measureWater()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseMeasurement(body, now) }
        }

    override suspend fun measureReferenceDistance(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspReferencePayload> =
        executeAndParse(endpoint, readTimeoutSeconds = 12L) { service, now ->
            val resp = service.measureReference()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseReference(body, now) }
        }

    override suspend fun fetchLogs(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspLogsBatchPayload> =
        executeAndParse(endpoint, readTimeoutSeconds = 20L) { service, now ->
            val resp = service.getLogs()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseLogs(body, now) }
        }

    override suspend fun getTankConfig(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspTankConfigPayload> =
        executeAndParse(endpoint) { service, now ->
            val resp = service.getTankConfig()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseTankConfig(body, now) }
        }

    override suspend fun updateTankConfig(
        endpoint: Esp8266ConnectionEndpoint,
        request: TankUpdateRequest
    ): Esp8266CallResult<EspTankConfigPayload> = executeAndParse(endpoint) { service, now ->
        val payload = linkedMapOf<String, Any?>(
            "tankShape" to request.tankShape.apiValue,
            "heightCm" to request.heightCm,
            "radiusCm" to request.radiusCm,
            "sideLengthCm" to request.sideLengthCm,
            "referenceDistanceCm" to request.referenceDistanceCm,
            "referenceVerified" to request.referenceVerified
        )
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val resp = service.updateTankConfig(body)
        parseHttpResponse(resp) { respText ->
            if (respText.isBlank()) {
                Esp8266CallResult.InvalidResponse("ESP8266 POST /api/tank returned empty body.")
            } else {
                Esp8266ResponseParser.parseTankConfig(respText, now)
            }
        }
    }

    override suspend fun getMedicineConfig(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspMedicineConfigPayload> =
        executeAndParse(endpoint) { service, now ->
            val resp = service.getMedicineConfig()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseMedicineConfig(body, now) }
        }

    override suspend fun updateMedicineConfig(
        endpoint: Esp8266ConnectionEndpoint,
        request: MedicineUpdateRequest
    ): Esp8266CallResult<EspMedicineConfigPayload> = executeAndParse(endpoint) { service, now ->
        val payload = linkedMapOf<String, Any?>(
            "dosageMlPerLiter" to request.dosageMlPerLiter,
            "capacityMl" to request.capacityMl,
            "currentQuantityMl" to request.currentQuantityMl
        )
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val resp = service.updateMedicineConfig(body)
        parseHttpResponse(resp) { respText ->
            Esp8266ResponseParser.parseMedicineConfig(respText, now)
        }
    }

    override suspend fun postRefill(
        endpoint: Esp8266ConnectionEndpoint,
        addedQuantityMl: Double
    ): Esp8266CallResult<EspMedicineConfigPayload> = executeAndParse(endpoint) { service, now ->
        val payload = mapOf("addedQuantityMl" to addedQuantityMl, "refillMl" to addedQuantityMl)
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val resp = service.postRefill(body)
        parseHttpResponse(resp) { respText ->
            Esp8266ResponseParser.parseMedicineConfig(respText, now)
        }
    }

    override suspend fun getPumpTestStatus(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspPumpTestPayload> =
        executeAndParse(endpoint) { service, now ->
            val resp = service.getPumpTestStatus()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parsePumpTest(body, now) }
        }

    override suspend fun triggerPumpTest(
        endpoint: Esp8266ConnectionEndpoint,
        durationSeconds: Int
    ): Esp8266CallResult<EspPumpTestPayload> = executeAndParse(
        endpoint = endpoint,
        readTimeoutSeconds = (durationSeconds + 10L).coerceIn(15L, 320L)
    ) { service, now ->
        val payload = mapOf("action" to "start", "durationSec" to durationSeconds)
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val resp = service.postPumpTest(body)
        parseHttpResponse(resp) { respText ->
            Esp8266ResponseParser.parsePumpTest(respText, now)
        }
    }

    override suspend fun savePumpCalibration(
        endpoint: Esp8266ConnectionEndpoint,
        request: CalibrationSaveRequest
    ): Esp8266CallResult<EspPumpTestPayload> = executeAndParse(endpoint) { service, now ->
        val payload = mapOf(
            "action" to "calibrate",
            "durationSec" to request.testDurationSeconds,
            "measuredMl" to request.measuredQuantityMl,
            "flowRateMlPerSec" to request.flowRateMlPerSec
        )
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val resp = service.postPumpTest(body)
        parseHttpResponse(resp) { respText ->
            Esp8266ResponseParser.parsePumpTest(respText, now)
        }
    }

    override suspend fun getAutoDosing(endpoint: Esp8266ConnectionEndpoint): Esp8266CallResult<EspAutoDosingPayload> =
        executeAndParse(endpoint) { service, now ->
            val resp = service.getAutoDosing()
            parseHttpResponse(resp) { body -> Esp8266ResponseParser.parseAutoDosing(body, now) }
        }

    override suspend fun updateAutoDosing(
        endpoint: Esp8266ConnectionEndpoint,
        enabled: Boolean,
        intervalMinutes: Int?
    ): Esp8266CallResult<EspAutoDosingPayload> = executeAndParse(endpoint) { service, now ->
        val payload = linkedMapOf<String, Any?>("enabled" to enabled)
        if (intervalMinutes != null) payload["intervalMinutes"] = intervalMinutes
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val resp = service.updateAutoDosing(body)
        parseHttpResponse(resp) { respText ->
            Esp8266ResponseParser.parseAutoDosing(respText, now)
        }
    }

    private suspend fun <T> executeAndParse(
        endpoint: Esp8266ConnectionEndpoint,
        readTimeoutSeconds: Long = 8L,
        block: suspend (Esp8266ApiService, Long) -> Esp8266CallResult<T>
    ): Esp8266CallResult<T> = withContext(Dispatchers.IO) {
        try {
            val service = buildService(endpoint, readTimeoutSeconds)
            val now = System.currentTimeMillis()
            block(service, now)
        } catch (e: SocketTimeoutException) {
            Esp8266CallResult.NetworkFailure(
                NetworkFailureType.TIMEOUT,
                "ESP8266 request timed out at ${endpoint.ipAddress}:${endpoint.port}."
            )
        } catch (e: UnknownHostException) {
            Esp8266CallResult.NetworkFailure(
                NetworkFailureType.INVALID_HOST,
                "Unable to resolve ESP8266 host '${endpoint.ipAddress}'."
            )
        } catch (e: ConnectException) {
            Esp8266CallResult.NetworkFailure(
                NetworkFailureType.CONNECTION_REFUSED,
                "Connection refused by ${endpoint.ipAddress}:${endpoint.port}. Verify ESP8266 power and Wi-Fi."
            )
        } catch (e: IOException) {
            Esp8266CallResult.NetworkFailure(
                NetworkFailureType.UNREACHABLE,
                e.message ?: "Network unreachable while communicating with ESP8266."
            )
        } catch (e: IllegalArgumentException) {
            Esp8266CallResult.NetworkFailure(
                NetworkFailureType.INVALID_HOST,
                e.message ?: "Invalid ESP8266 URL configuration."
            )
        }
    }

    private fun <T> parseHttpResponse(
        response: Response<ResponseBody>,
        parser: (String) -> Esp8266CallResult<T>
    ): Esp8266CallResult<T> {
        val code = response.code()
        if (code == 401 || code == 403) {
            return Esp8266CallResult.AuthFailure(
                httpCode = code,
                detail = "Authentication failed (HTTP $code). Verify ESP8266 username and password."
            )
        }

        val rawSuccess = response.body()?.string()
        val rawError = response.errorBody()?.string()

        if (!response.isSuccessful) {
            val (errCode, errMsg) = Esp8266ResponseParser.extractErrorDetail(rawError)
            return Esp8266CallResult.DeviceRejected(
                httpCode = code,
                errorCode = errCode,
                detail = errMsg ?: "ESP8266 returned HTTP $code."
            )
        }

        val bodyText = rawSuccess.orEmpty()
        if (bodyText.isBlank()) {
            return Esp8266CallResult.InvalidResponse("ESP8266 returned empty HTTP $code response body.")
        }

        return parser(bodyText)
    }
}
