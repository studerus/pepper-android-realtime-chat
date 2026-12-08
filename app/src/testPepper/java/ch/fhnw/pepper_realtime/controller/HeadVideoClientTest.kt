package ch.fhnw.pepper_realtime.controller

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class HeadVideoClientTest {
    private var time = 0L
    private var calls = 0
    private var status = 200
    private var id = "10"
    private var offline = false
    private var age: String? = null
    private val jpeg = byteArrayOf(1, 2, 3)
    private val reader = HeadVideoClient(OkHttpClient.Builder().addInterceptor { chain ->
        calls++
        if (offline) throw IOException("offline")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(status).message("test").header("X-Frame-Id", id)
            .apply { age?.let { header("X-Frame-Age-Ms", it) } }
            .header("X-Cache-Age-Ms", "0")
            .body(jpeg.toResponseBody("image/jpeg".toMediaType())).build()
    }.build()) { time }

    @Test fun directedFramesBypassCacheAndDuplicatesTriggerFallback() {
        assertNull(reader.next(directed = true))
        assertEquals(0, calls)
        assertArrayEquals(jpeg, reader.next(false)?.jpeg)
        assertNull(reader.next(false))
        id = "11"
        time = 29999
        assertNull(reader.next(false))
        assertEquals(2, calls)
        time++
        assertArrayEquals(jpeg, reader.next(false)?.jpeg)
    }

    @Test fun oldOrUnreachableServerBacksOffAndRecovers() {
        status = 404
        assertNull(reader.next(false))
        status = 200
        offline = true
        time = 30000
        assertNull(reader.next(false))
        offline = false
        assertNull(reader.next(false))
        assertEquals(2, calls)
        time = 60000
        assertArrayEquals(jpeg, reader.next(false)?.jpeg)
    }

    @Test fun timingIsOptionalAndBelongsToTheReturnedFrame() {
        listOf(null, "34", "-1", "bad").forEachIndexed { index, header ->
            id = (index + 1).toString()
            age = header
            val frame = requireNotNull(reader.next(false))
            assertEquals(if (header == "34") 34L else null, frame.frameAgeMs)
            assertEquals(0L, frame.cacheAgeMs)
        }
    }
}
