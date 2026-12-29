package com.healthcare.core.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * HTTP client for the Healthcare cloud API. Every authenticated request is
 * signed with the device's Ed25519 key; the canonical string covers the method,
 * the URL path (including the server base path, without query), SHA-256 of the
 * body, a unix timestamp and a random single-use nonce.
 */
class ApiClient(
    baseUrl: String,
    private val identity: DeviceIdentity? = null,
    private val http: OkHttpClient = defaultHttpClient(),
) {
    val baseUrl: String = baseUrl.trim().trimEnd('/')
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
    }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    // ---- unauthenticated ----
    fun registerDevice(role: String, platform: String, name: String, publicKey: String, signature: String): RegisterResponse {
        val body = json.encodeToString(RegisterRequest(role, platform, name, publicKey, signature))
        return execute("POST", "$baseUrl/v1/devices/register", body, RegisterResponse.serializer(), signed = false)
    }

    // ---- authenticated ----
    fun createBindCode(): BindCodeResponse =
        authed("POST", "/v1/bind-codes", null, BindCodeResponse.serializer())

    fun redeem(code: String): RedeemResponse =
        authed("POST", "/v1/bindings/redeem", json.encodeToString(RedeemRequest(code)), RedeemResponse.serializer())

    fun getBindings(): BindingListResponse =
        authed("GET", "/v1/bindings", null, BindingListResponse.serializer())

    fun confirmBinding(id: String, approve: Boolean): OkResponse =
        authed("POST", "/v1/bindings/$id/confirm", json.encodeToString(ConfirmRequest(approve)), OkResponse.serializer())

    fun revokeBinding(id: String): OkResponse =
        authed("DELETE", "/v1/bindings/$id", null, OkResponse.serializer())

    fun getShareSettings(): ShareSettingsDto =
        authed("GET", "/v1/share-settings", null, ShareSettingsDto.serializer())

    fun putShareSettings(settings: ShareSettingsDto): ShareSettingsDto =
        authed("PUT", "/v1/share-settings", json.encodeToString(settings), ShareSettingsDto.serializer())

    fun deleteElderData(): OkResponse =
        authed("DELETE", "/v1/elders/me/data", null, OkResponse.serializer())

    fun push(changes: List<PushChangeDto>): PushResponse =
        authed("POST", "/v1/sync/push", json.encodeToString(PushRequest(changes)), PushResponse.serializer())

    fun snapshot(elderId: String): SnapshotResponse =
        authed("GET", "/v1/elders/$elderId/snapshot", null, SnapshotResponse.serializer())

    fun changes(elderId: String, sinceSeq: Long, limit: Int = 200): ChangesResponse =
        authed("GET", "/v1/elders/$elderId/changes?since_seq=$sinceSeq&limit=$limit", null, ChangesResponse.serializer())

    private fun <T> authed(method: String, pathAndQuery: String, body: String?, serializer: KSerializer<T>): T =
        execute(method, "$baseUrl$pathAndQuery", body, serializer, signed = true)

    private fun <T> execute(
        method: String,
        url: String,
        body: String?,
        serializer: KSerializer<T>,
        signed: Boolean,
    ): T {
        val bodyBytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        val builder = Request.Builder().url(url)
        if (signed) {
            val id = identity?.deviceId ?: throw ApiException("NOT_REGISTERED", "设备尚未注册，请检查网络后重试", 0)
            val ts = (System.currentTimeMillis() / 1000).toString()
            val nonce = DeviceIdentity.randomNonce()
            val canonical = DeviceIdentity.requestCanonical(method, parsePath(url), bodyBytes, ts, nonce)
            val signature = identity.signBase64(canonical)
            builder.header("X-Device-Id", id)
                .header("X-Timestamp", ts)
                .header("X-Nonce", nonce)
                .header("X-Signature", signature)
        }
        val requestBody = when {
            body != null -> bodyBytes.toRequestBody(jsonMedia)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody(jsonMedia)
            else -> null
        }
        builder.method(method, requestBody)
        http.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val err = runCatching { json.decodeFromString(ApiErrorBody.serializer(), raw) }.getOrNull()
                throw ApiException(err?.code ?: "HTTP_${resp.code}", err?.message ?: "请求失败（${resp.code}）", resp.code)
            }
            if (raw.isBlank()) {
                // Only used by OkResponse endpoints; callers always get a JSON body in practice.
                return json.decodeFromString(serializer, raw.ifBlank { "{}" })
            }
            return json.decodeFromString(serializer, raw)
        }
    }

    private fun parsePath(url: String): String =
        url.toHttpUrlOrNull()?.encodedPath ?: throw ApiException("BAD_URL", "后台地址无效", 0)

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
