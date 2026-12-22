package com.furflix.app.data.remote

import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpEngineTransportFallbackTest {

    @Test
    fun `detects Cronet multiple Content-Disposition and header strictness errors for OkHttp fallback`() {
        val sampleError = "Exception in CronetUrlRequest: net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION, ErrorCode=11, InternalErrorCode=-349, Retryable=false"
        assertTrue(HttpEngineTransport.isCronetHeaderStrictnessError(sampleError))
        assertTrue(HttpEngineTransport.isCronetHeaderStrictnessError("InternalErrorCode=-349"))
        assertTrue(HttpEngineTransport.isCronetHeaderStrictnessError("net::ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_LENGTH"))
        assertTrue(HttpEngineTransport.isCronetHeaderStrictnessError("net::ERR_INVALID_HTTP_RESPONSE"))
        assertFalse(HttpEngineTransport.isCronetHeaderStrictnessError("net::ERR_CONNECTION_TIMED_OUT"))
    }

    @Test
    fun `preemptively routes FA download URLs containing commas straight to OkHttp`() {
        val commaStoryReq = Request.Builder()
            .url("https://d.furaffinity.net/download/art/guy8136/stories/1689570850/1689570850.guy8136_don%E2%80%99t_worry_little_guy,_their_bark%E2%80%99s_worse_than_their_bite.docx")
            .build()
        assertFalse(HttpEngineTransport.isEligible(commaStoryReq))

        val commaPdfReq = Request.Builder()
            .url("https://d.furaffinity.net/download/art/xsini/stories/1761777855/1761777698.xsini_the_monster_hunter_con-sume_party_2,_part_1_of_4__v7cgd_-_compressed_.pdf")
            .build()
        assertFalse(HttpEngineTransport.isEligible(commaPdfReq))

        val normalArtworkReq = Request.Builder()
            .url("https://d.furaffinity.net/art/jakeshepherd502/1797744353/1797744254.jakeshepherd502_12dog26_-_day_7.png")
            .build()
        assertTrue(HttpEngineTransport.isEligible(normalArtworkReq))
    }
}
