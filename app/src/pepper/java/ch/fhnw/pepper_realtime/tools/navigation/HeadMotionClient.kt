package ch.fhnw.pepper_realtime.tools.navigation

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Lightweight client for Pepper's head-server NAOqi ALMotion velocity endpoints.
 * Talks directly over Pepper's internal tablet-to-head link (198.18.0.1:5000).
 */
internal class HeadMotionClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val client: OkHttpClient = defaultHttp
) {
    companion object {
        private const val TAG = "HeadMotionClient"
        private const val DEFAULT_BASE_URL = "http://198.18.0.1:5000"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val defaultHttp = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(400, TimeUnit.MILLISECONDS)
            .callTimeout(500, TimeUnit.MILLISECONDS)
            .build()
    }

    fun isAvailable(): Boolean {
        val request = Request.Builder()
            .url("$baseUrl/motion/status")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val raw = response.body?.string().orEmpty()
                val json = JSONObject(raw)
                json.optBoolean("available", false) &&
                    json.optBoolean("awake", false) &&
                    json.optBoolean("collision_protection", false)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Head motion status unavailable: ${e.message}")
            false
        }
    }

    fun sendVelocity(vx: Double, vy: Double, vtheta: Double, ttlMs: Int = 600): Boolean {
        val body = JSONObject().apply {
            put("vx", vx)
            put("vy", vy)
            put("vtheta", vtheta)
            put("ttl_ms", ttlMs)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val request = Request.Builder()
            .url("$baseUrl/motion/velocity")
            .post(body)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: IOException) {
            Log.w(TAG, "sendVelocity failed: ${e.message}")
            false
        }
    }

    fun stopMove(): Boolean {
        val request = Request.Builder()
            .url("$baseUrl/motion/stop")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: IOException) {
            Log.w(TAG, "stopMove failed: ${e.message}")
            false
        }
    }
}
