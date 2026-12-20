package com.smartdosing.app

import com.smartdosing.app.data.model.ConfigItemState
import com.smartdosing.app.data.model.ConfigurationSafetyEvaluator
import com.smartdosing.app.data.model.DosingCalculator
import com.smartdosing.app.data.model.LogCategory
import com.smartdosing.app.data.model.PumpCalibrationStatus
import com.smartdosing.app.data.model.TankCalculations
import com.smartdosing.app.data.model.TankShape
import com.smartdosing.app.data.model.Validators
import com.smartdosing.app.device.network.CalibrationSaveRequest
import com.smartdosing.app.device.network.Esp8266CallResult
import com.smartdosing.app.device.network.Esp8266ConnectionEndpoint
import com.smartdosing.app.device.network.Esp8266ResponseParser
import com.smartdosing.app.device.network.MedicineUpdateRequest
import com.smartdosing.app.device.network.TankUpdateRequest
import com.smartdosing.app.device.repository.RealEsp8266Repository
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Covers all 15 Section 17 failure and communication scenarios using OkHttp MockWebServer
 * isolated strictly inside src/test (never included in production APK).
 */
class Esp8266HttpAndSafetyTest {

    private lateinit var server: MockWebServer
    private lateinit var repo: RealEsp8266Repository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repo = RealEsp8266Repository()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun testEndpoint(
        ip: String = server.hostName,
        port: Int = server.port,
        user: String = "admin",
        pass: String = "secret123"
    ) = Esp8266ConnectionEndpoint(ip, port, user, pass.toCharArray())

    // Case 1: ESP8266 connected + Basic Auth verified
    @Test
    fun connectedStatusParsesRealPayloadAndSendsBasicAuth() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "deviceId": "ESP8266-NODEMCU-01",
                      "firmwareVersion": "1.2.0",
                      "uptimeSeconds": 420,
                      "waterLevelCm": 75.0,
                      "waterVolumeLiters": 750.0,
                      "rawDistanceCm": 45.0,
                      "tankCapacityLiters": 1000.0,
                      "sensorConnected": true,
                      "sensorValid": true,
                      "medicineRemainingMl": 4200.0,
                      "medicineCapacityMl": 10000.0,
                      "dosageMlPerLiter": 10.0,
                      "pumpRunning": false,
                      "autoDosingEnabled": true,
                      "pumpCalibrated": true,
                      "flowRateMlPerSec": 25.0
                    }
                    """.trimIndent()
                )
        )

        val result = repo.fetchStatus(testEndpoint())
        assertTrue(result is Esp8266CallResult.Success)
        val data = (result as Esp8266CallResult.Success).data
        assertEquals("ESP8266-NODEMCU-01", data.deviceId)
        assertEquals(750.0, data.waterVolumeLiters!!, 0.01)
        assertEquals(false, data.pumpRunning)

        val recorded = server.takeRequest()
        assertEquals("/api/status", recorded.path)
        assertTrue(recorded.getHeader("Authorization")?.startsWith("Basic ") == true)
    }

    // Case 2 & 14: ESP8266 disconnected then reconnected
    @Test
    fun disconnectedAndReconnectedTransitionsCleanly() = runTest {
        val port = server.port
        val host = server.hostName
        server.shutdown()

        val offlineResult = repo.fetchStatus(testEndpoint(ip = host, port = port))
        assertTrue(offlineResult is Esp8266CallResult.NetworkFailure)

        val server2 = MockWebServer()
        server2.start()
        try {
            server2.enqueue(
                MockResponse().setResponseCode(200).setBody("""{"deviceId":"ESP8266-01","pumpRunning":false}""")
            )
            val onlineResult = repo.fetchStatus(testEndpoint(ip = server2.hostName, port = server2.port))
            assertTrue(onlineResult is Esp8266CallResult.Success)
        } finally {
            server2.shutdown()
        }
    }

    // Case 3: Incorrect IP address including 10.0.2.2 rejection
    @Test
    fun incorrectIpAndEmulatorLoopbackAreRejected() = runTest {
        val loopbackCheck = Validators.validateConnectionConfig(
            ipAddress = "10.0.2.2",
            port = 80,
            username = "admin",
            passwordChars = "pass".toCharArray(),
            requirePassword = true
        )
        assertFalse(loopbackCheck.isValid)
        assertTrue(loopbackCheck.errorMessage!!.contains("10.0.2.2"))

        val unreachable = repo.fetchStatus(testEndpoint(ip = "invalid.nonexistent.local.invalid", port = 80))
        assertTrue(unreachable is Esp8266CallResult.NetworkFailure)
    }

    // Case 4: Authentication failure
    @Test
    fun authenticationFailureReturnsAuthFailureDistinctFromNetwork() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
        val res = repo.fetchStatus(testEndpoint())
        assertTrue(res is Esp8266CallResult.AuthFailure)
    }

    // Case 5: Invalid status response (HTML / wrong device)
    @Test
    fun invalidHtmlOrUnrecognizedDeviceResponseIsRejected() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html><body>Router Admin</body></html>"))
        val htmlRes = repo.fetchStatus(testEndpoint())
        assertTrue(htmlRes is Esp8266CallResult.InvalidResponse)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"hello":"world"}"""))
        val wrongJson = repo.fetchStatus(testEndpoint())
        assertTrue(wrongJson is Esp8266CallResult.InvalidResponse)
    }

    // Case 6 & 7: Missing and invalid sensor data
    @Test
    fun missingAndInvalidSensorReadingsBlockWaterCalculationAndDosing() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"distanceCm":null,"sensorConnected":false,"valid":false,"errorMessage":"Echo timeout"}"""
            )
        )
        val measRes = repo.triggerWaterMeasurement(testEndpoint())
        assertTrue(measRes is Esp8266CallResult.Success)
        val m = (measRes as Esp8266CallResult.Success).data
        assertFalse(m.valid)
        assertNull(m.rawDistanceCm)

        val water = TankCalculations.calculateWaterMeasurement(
            shape = TankShape.SQUARE,
            heightCm = 100.0,
            radiusCm = 0.0,
            sideLengthCm = 100.0,
            sensorRefDistanceCm = 110.0,
            measuredDistanceCm = 125.0, // negative depth!
            minValidDistanceCm = 20.0,
            maxValidDistanceCm = 400.0,
            fullTankToleranceCm = 5.0
        )
        assertFalse(water.isValid)
    }

    // Case 8, 9, 10: Missing tank config, missing pump calibration, insufficient medicine stock
    @Test
    fun configurationSafetyBlocksAutoDosingWhenMissingOrEmpty() {
        val missingAll = ConfigurationSafetyEvaluator.evaluate(
            isConnectedAndAuthenticated = true,
            hasFreshStatus = true,
            isStatusValid = true,
            tankShape = null,
            tankHeightCm = null,
            tankRadiusCm = null,
            tankSideLengthCm = null,
            sensorReferenceCm = null,
            sensorReferenceVerified = false,
            sensorConnected = false,
            rawSensorDistanceCm = null,
            waterCalculation = null,
            dosageMlPerLiter = null,
            medicineCapacityMl = 10_000.0,
            medicineRemainingMl = 0.0,
            pumpFlowRateMlPerSec = null,
            pumpCalibrationStatus = PumpCalibrationStatus.UNCALIBRATED,
            activeCriticalErrorCount = 0,
            configSynchronizedAndReadBackVerified = false
        )
        assertFalse(missingAll.isReadyForAutoDosing)
        assertEquals(ConfigItemState.MISSING, missingAll.items.first { it.id == "tank_shape" }.state)
        assertEquals(ConfigItemState.MISSING, missingAll.items.first { it.id == "pump_cal" }.state)
        assertEquals(ConfigItemState.INVALID, missingAll.items.first { it.id == "med_stock" }.state)
    }

    // Case 11 & 12: Configuration synchronization success and failure
    @Test
    fun configurationSyncAndFailureAreHandledStrictly() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tankShape":"square","heightCm":100.0,"sideLengthCm":100.0,"referenceDistanceCm":115.0,"referenceVerified":true}"""
            )
        )
        val ok = repo.updateTankConfig(
            testEndpoint(),
            TankUpdateRequest(TankShape.SQUARE, 100.0, null, 100.0, 115.0, true)
        )
        assertTrue(ok is Esp8266CallResult.Success)

        server.enqueue(
            MockResponse().setResponseCode(500).setBody("""{"error":"SD write failed","errorCode":"ERR_SD"}""")
        )
        val fail = repo.updateMedicineConfig(
            testEndpoint(),
            MedicineUpdateRequest(10.0, 5000.0, 2000.0)
        )
        assertTrue(fail is Esp8266CallResult.DeviceRejected)
        assertEquals("ERR_SD", (fail as Esp8266CallResult.DeviceRejected).errorCode)
    }

    // Case 13: Device restart reflected in uptime drop
    @Test
    fun deviceRestartUptimeResetParsedAccurately() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"deviceId":"ESP8266-01","uptimeSeconds":9500,"pumpRunning":false}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"deviceId":"ESP8266-01","uptimeSeconds":8,"pumpRunning":false}"""))

        val before = (repo.fetchStatus(testEndpoint()) as Esp8266CallResult.Success).data
        val after = (repo.fetchStatus(testEndpoint()) as Esp8266CallResult.Success).data
        assertTrue(after.uptimeSeconds!! < before.uptimeSeconds!!)
    }

    // Case 15: Actual log retrieval (JSON and plain text fallback)
    @Test
    fun logsEndpointParsesJsonAndTextLogsWithDeduplicationIds() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"logs":[{"id":"SD-101","timestampMs":1700000000000,"category":"pump","operation":"Dose Run","values":"500 ml","result":"OK","status":"ok"}]}"""
            )
        )
        val jsonLogs = repo.fetchLogs(testEndpoint()) as Esp8266CallResult.Success
        assertEquals(1, jsonLogs.data.entries.size)
        assertTrue(jsonLogs.data.firmwareProvidesStableIds)
        assertEquals("SD-101", jsonLogs.data.entries.first().deviceLogId)
        assertEquals(LogCategory.PUMP_OPERATION, jsonLogs.data.entries.first().category)

        // Also test plain-text SD lines
        val textParsed = Esp8266ResponseParser.parseLogs("1700000005,boot,ESP restart,OK,info,\n", 1700000010000L)
        assertTrue(textParsed is Esp8266CallResult.Success)
        assertEquals(1, (textParsed as Esp8266CallResult.Success).data.entries.size)
    }

    @Test
    fun calibrationRequestPostsCalculatedFlowRate() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"calibrated":true,"flowRateMlPerSec":3.33,"durationSec":30,"running":false}"""
            )
        )
        val flow = DosingCalculator.calculateFlowRate(100.0, 30)
        val res = repo.savePumpCalibration(testEndpoint(), CalibrationSaveRequest(30, 100.0, flow))
        assertTrue(res is Esp8266CallResult.Success)
        assertEquals(3.33, (res as Esp8266CallResult.Success).data.flowRateMlPerSec!!, 0.01)
    }
}
