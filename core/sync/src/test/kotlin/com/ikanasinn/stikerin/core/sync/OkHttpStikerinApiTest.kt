package com.ikanasinn.stikerin.core.sync

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.sync.api.ApiException
import com.ikanasinn.stikerin.core.sync.api.OkHttpStikerinApi
import com.ikanasinn.stikerin.core.sync.api.SavePackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class OkHttpStikerinApiTest {
    private val server = MockWebServer()
    private val refreshes = mutableListOf<Boolean>()
    private lateinit var api: OkHttpStikerinApi

    @Before
    fun setUp() {
        server.start()
        api = OkHttpStikerinApi(
            baseUrl = server.url("/").toString(),
            client = OkHttpClient(),
            tokens = { force -> refreshes += force; if (force) "fresh" else "old" },
            io = Dispatchers.IO,
        )
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun me_sendsBearerTokenAndReadsEnvelope() = runTest {
        server.enqueue(json(200, """{"success":true,"message":"ok","errors":[],"data":{"id":"u1","roles":["User"],"quotaBytes":200,"usedBytes":50,"remainingBytes":150}}"""))

        val me = api.me()

        assertThat(me.usedBytes).isEqualTo(50)
        val request = server.takeRequest()
        assertThat(request.url.encodedPath).isEqualTo("/api/v1/users/me")
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer old")
    }

    @Test
    fun unauthorized_retriesOnceWithRefreshedToken() = runTest {
        server.enqueue(json(401, """{"success":false,"message":"no","errors":[]}"""))
        server.enqueue(json(200, """{"success":true,"data":{"packs":[],"nextSince":"2026-12-07T00:00:00Z"}}"""))

        val changes = api.packsChangedSince("2026-01-01T00:00:00Z")

        assertThat(changes.nextSince).isEqualTo("2026-12-07T00:00:00Z")
        assertThat(refreshes).containsExactly(false, true).inOrder()
        server.takeRequest()
        val retry = server.takeRequest()
        assertThat(retry.headers["Authorization"]).isEqualTo("Bearer fresh")
        assertThat(retry.url.queryParameter("since")).isEqualTo("2026-01-01T00:00:00Z")
    }

    @Test
    fun errorCodes_becomeTypedExceptions() = runTest {
        server.enqueue(json(409, """{"success":false,"message":"Version mismatch","errors":[]}"""))
        server.enqueue(json(413, """{"success":false,"message":"Quota","errors":[]}"""))
        server.enqueue(json(400, """{"success":false,"message":"Invalid","errors":["name required"]}"""))

        val body = SavePackDto("p1", "A", "B", false, null, emptyList(), baseVersion = 2)
        val conflict = runCatching { api.updatePack(body) }.exceptionOrNull()
        val quota = runCatching { api.createPack(body) }.exceptionOrNull()
        val invalid = runCatching { api.createPack(body) }.exceptionOrNull()

        assertThat(conflict).isInstanceOf(ApiException.Conflict::class.java)
        assertThat(conflict).hasMessageThat().isEqualTo("Version mismatch")
        assertThat(quota).isInstanceOf(ApiException.QuotaExceeded::class.java)
        assertThat((invalid as ApiException.BadRequest).errors).containsExactly("name required")
    }

    @Test
    fun createPack_postsWithoutBaseVersion_updatePutsWithIt() = runTest {
        val pack = """{"success":true,"data":{"id":"p1","name":"A","author":"B","isAnimated":false,"version":1,"stickers":[]}}"""
        server.enqueue(json(201, pack))
        server.enqueue(json(200, pack))
        val body = SavePackDto("p1", "A", "B", false, null, emptyList(), baseVersion = 4)

        api.createPack(body)
        api.updatePack(body)

        val create = server.takeRequest()
        assertThat(create.method).isEqualTo("POST")
        assertThat(create.body!!.utf8()).doesNotContain("baseVersion")
        val update = server.takeRequest()
        assertThat(update.method).isEqualTo("PUT")
        assertThat(update.url.encodedPath).isEqualTo("/api/v1/packs/p1")
        assertThat(update.body!!.utf8()).contains("\"baseVersion\":4")
    }

    @Test
    fun deletePack_acceptsAnswerWithoutData() = runTest {
        server.enqueue(json(200, """{"success":true,"message":"Deleted","errors":[]}"""))

        api.deletePack("p1")

        assertThat(server.takeRequest().method).isEqualTo("DELETE")
    }

    private fun json(code: Int, body: String) = MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()
}
