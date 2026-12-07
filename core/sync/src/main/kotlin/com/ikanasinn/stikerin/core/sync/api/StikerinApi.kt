package com.ikanasinn.stikerin.core.sync.api

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException

/** The Stikerin backup API (see the stikerin-api repository's README). */
interface StikerinApi {
    suspend fun me(): UserDto

    /** Packs changed since [since] (null = all), tombstones included. */
    suspend fun packsChangedSince(since: String?): PackChangesDto

    suspend fun getPack(id: String): PackDto

    suspend fun createPack(pack: SavePackDto): PackDto

    suspend fun updatePack(pack: SavePackDto): PackDto

    suspend fun deletePack(id: String)

    suspend fun requestUpload(request: UploadRequestDto): UploadDto

    /** PUTs [file] to a presigned upload URL. */
    suspend fun upload(url: String, file: File)

    suspend fun confirm(fileId: String): FileDto

    suspend fun downloadUrl(fileId: String): DownloadDto

    /** GETs a presigned download URL into [target]. */
    suspend fun download(url: String, target: File)

    /** Deletes the account and everything backed up. */
    suspend fun deleteAccount()
}

/** Supplies access tokens; [forceRefresh] after the API answered 401 with the current one. */
fun interface AccessTokenProvider {
    suspend fun token(forceRefresh: Boolean): String
}

class OkHttpStikerinApi(
    baseUrl: String,
    private val client: OkHttpClient,
    private val tokens: AccessTokenProvider,
    private val io: CoroutineDispatcher,
) : StikerinApi {
    private val api: HttpUrl = baseUrl.trimEnd('/').plus("/api/v1/").toHttpUrl()

    override suspend fun me(): UserDto = call(get("users/me"), UserDto.serializer())

    override suspend fun packsChangedSince(since: String?): PackChangesDto {
        val url = api.newBuilder().addPathSegment("packs").apply {
            if (since != null) addQueryParameter("since", since)
        }.build()
        return call(Request.Builder().url(url).get(), PackChangesDto.serializer())
    }

    override suspend fun getPack(id: String): PackDto = call(get("packs/$id"), PackDto.serializer())

    override suspend fun createPack(pack: SavePackDto): PackDto =
        call(Request.Builder().url(url("packs")).post(json(pack.copy(baseVersion = null))), PackDto.serializer())

    override suspend fun updatePack(pack: SavePackDto): PackDto =
        call(Request.Builder().url(url("packs/${pack.id}")).put(json(pack)), PackDto.serializer())

    override suspend fun deletePack(id: String) {
        callForData(Request.Builder().url(url("packs/$id")).delete(), JsonElement.serializer())
    }

    override suspend fun requestUpload(request: UploadRequestDto): UploadDto =
        call(Request.Builder().url(url("files/upload-url")).post(json(request)), UploadDto.serializer())

    override suspend fun upload(url: String, file: File) {
        val request = Request.Builder().url(url).put(file.asRequestBody(OCTET_STREAM)).build()
        execute(request).use { response ->
            if (!response.isSuccessful) throw ApiException.Http(response.code, "Upload failed")
        }
    }

    override suspend fun confirm(fileId: String): FileDto =
        call(Request.Builder().url(url("files/$fileId/confirm")).post(EMPTY_BODY), FileDto.serializer())

    override suspend fun downloadUrl(fileId: String): DownloadDto =
        call(get("files/$fileId/download-url"), DownloadDto.serializer())

    override suspend fun download(url: String, target: File) {
        execute(Request.Builder().url(url).get().build()).use { response ->
            if (!response.isSuccessful) throw ApiException.Http(response.code, "Download failed")
            val body = response.body
            target.parentFile?.mkdirs()
            runInterruptible(io) {
                body.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
    }

    override suspend fun deleteAccount() {
        callForData(Request.Builder().url(url("users/me")).delete(), JsonElement.serializer())
    }

    private fun get(path: String) = Request.Builder().url(url(path)).get()

    private fun url(path: String): HttpUrl = api.resolve(path) ?: throw IOException("Bad path $path")

    private inline fun <reified T> json(body: T): RequestBody =
        JSON.encodeToString(body).toRequestBody(JSON_MEDIA_TYPE)

    private suspend fun <T> call(builder: Request.Builder, serializer: KSerializer<T>): T =
        callForData(builder, serializer) ?: throw IOException("Empty response")

    /** Sends an authorized API call; on 401 it retries once with a refreshed token. Returns `data`. */
    private suspend fun <T> callForData(builder: Request.Builder, serializer: KSerializer<T>): T? {
        var response = execute(builder.header(AUTHORIZATION, BEARER + tokens.token(false)).build())
        if (response.code == UNAUTHORIZED) {
            response.close()
            response = execute(builder.header(AUTHORIZATION, BEARER + tokens.token(true)).build())
        }
        return response.use { parse(it, serializer) }
    }

    private fun <T> parse(response: Response, serializer: KSerializer<T>): T? {
        val text = response.body.string()
        val envelope = runCatching {
            JSON.decodeFromString(ApiEnvelope.serializer(serializer), text)
        }.getOrNull()
        if (!response.isSuccessful) {
            val message = envelope?.message
            throw when (response.code) {
                400 -> ApiException.BadRequest(message, envelope?.errors.orEmpty())
                401 -> ApiException.Unauthorized(message)
                403 -> ApiException.Forbidden(message)
                404 -> ApiException.NotFound(message)
                409 -> ApiException.Conflict(message)
                413 -> ApiException.QuotaExceeded(message)
                else -> ApiException.Http(response.code, message)
            }
        }
        if (envelope == null) throw IOException("Unreadable response")
        return envelope.data
    }

    private suspend fun execute(request: Request): Response =
        runInterruptible(io) { client.newCall(request).execute() }

    internal companion object {
        val JSON = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)
        private const val AUTHORIZATION = "Authorization"
        private const val BEARER = "Bearer "
        private const val UNAUTHORIZED = 401
    }
}
