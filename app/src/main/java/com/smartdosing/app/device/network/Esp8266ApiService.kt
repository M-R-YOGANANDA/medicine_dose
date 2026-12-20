package com.smartdosing.app.device.network

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/**
 * Retrofit service covering the verified ESP8266 firmware endpoint paths.
 * Uses Response<ResponseBody> so HTTP auth failures, non-JSON error pages,
 * malformed responses, and partial fields can be strictly validated before display.
 */
interface Esp8266ApiService {

    @GET("api/status")
    suspend fun getStatus(): Response<ResponseBody>

    @GET("api/measure")
    suspend fun measureWater(): Response<ResponseBody>

    @GET("api/reference")
    suspend fun measureReference(): Response<ResponseBody>

    @GET("api/logs")
    suspend fun getLogs(): Response<ResponseBody>

    @GET("api/tank")
    suspend fun getTankConfig(): Response<ResponseBody>

    @POST("api/tank")
    suspend fun updateTankConfig(@Body body: RequestBody): Response<ResponseBody>

    @GET("api/medicine")
    suspend fun getMedicineConfig(): Response<ResponseBody>

    @POST("api/medicine")
    suspend fun updateMedicineConfig(@Body body: RequestBody): Response<ResponseBody>

    @GET("api/refill")
    suspend fun getRefillInfo(): Response<ResponseBody>

    @POST("api/refill")
    suspend fun postRefill(@Body body: RequestBody): Response<ResponseBody>

    @GET("api/pump-test")
    suspend fun getPumpTestStatus(): Response<ResponseBody>

    @POST("api/pump-test")
    suspend fun postPumpTest(@Body body: RequestBody): Response<ResponseBody>

    @GET("api/auto")
    suspend fun getAutoDosing(): Response<ResponseBody>

    @POST("api/auto")
    suspend fun updateAutoDosing(@Body body: RequestBody): Response<ResponseBody>
}
