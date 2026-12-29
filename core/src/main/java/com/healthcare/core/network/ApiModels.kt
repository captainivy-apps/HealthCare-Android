package com.healthcare.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class RegisterRequest(
    val role: String,
    val platform: String,
    val name: String,
    @SerialName("public_key") val publicKey: String,
    val signature: String,
)

@Serializable
data class RegisterResponse(
    @SerialName("device_id") val deviceId: String,
    val role: String = "",
    val existing: Boolean = false,
)

@Serializable
data class BindCodeResponse(
    val code: String,
    @SerialName("base_url") val baseUrl: String = "",
    @SerialName("qr_payload") val qrPayload: String,
    @SerialName("expires_at") val expiresAt: String = "",
    @SerialName("ttl_seconds") val ttlSeconds: Int = 600,
)

@Serializable
data class RedeemRequest(val code: String)

@Serializable
data class ShareSettingsDto(
    @SerialName("share_meds") val shareMeds: Boolean = true,
    @SerialName("share_followups") val shareFollowups: Boolean = true,
    @SerialName("share_stock") val shareStock: Boolean = true,
    @SerialName("share_profile") val shareProfile: Boolean = false,
    @SerialName("share_diet") val shareDiet: Boolean = false,
    @SerialName("require_confirm") val requireConfirm: Boolean = false,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class RedeemResponse(
    @SerialName("binding_id") val bindingId: String,
    @SerialName("elder_id") val elderId: String,
    @SerialName("family_id") val familyId: String,
    val status: String,
    @SerialName("share_settings") val shareSettings: ShareSettingsDto = ShareSettingsDto(),
)

@Serializable
data class BindingDto(
    val id: String,
    @SerialName("elder_id") val elderId: String? = null,
    @SerialName("family_id") val familyId: String? = null,
    @SerialName("counterpart_id") val counterpartId: String = "",
    @SerialName("counterpart_name") val counterpartName: String = "",
    val status: String,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("counterpart_last_seen_at") val counterpartLastSeenAt: String = "",
    @SerialName("elder_label") val elderLabel: String = "",
)

@Serializable
data class BindingListResponse(val bindings: List<BindingDto> = emptyList())

@Serializable
data class ConfirmRequest(val approve: Boolean)

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class PushChangeDto(
    val entity: String,
    @SerialName("entity_id") val entityId: String,
    val version: Long,
    val deleted: Boolean,
    val payload: JsonElement,
)

@Serializable
data class PushRequest(val changes: List<PushChangeDto>)

@Serializable
data class PushResponse(
    val accepted: Int = 0,
    val skipped: Int = 0,
    @SerialName("latest_seq") val latestSeq: Long = 0,
    @SerialName("server_time") val serverTime: String = "",
)

@Serializable
data class SyncObjectDto(
    val entity: String,
    @SerialName("entity_id") val entityId: String,
    val version: Long,
    val deleted: Boolean = false,
    val payload: JsonElement,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class SnapshotResponse(
    @SerialName("elder_id") val elderId: String,
    @SerialName("latest_seq") val latestSeq: Long = 0,
    val shared: ShareSettingsDto = ShareSettingsDto(),
    val objects: List<SyncObjectDto> = emptyList(),
    @SerialName("server_time") val serverTime: String = "",
)

@Serializable
data class ChangeItemDto(
    val seq: Long,
    val entity: String,
    @SerialName("entity_id") val entityId: String,
    val version: Long,
    val deleted: Boolean = false,
    val payload: JsonElement,
)

@Serializable
data class ChangesResponse(
    val items: List<ChangeItemDto> = emptyList(),
    @SerialName("next_seq") val nextSeq: Long = 0,
    @SerialName("has_more") val hasMore: Boolean = false,
    val shared: ShareSettingsDto = ShareSettingsDto(),
    @SerialName("server_time") val serverTime: String = "",
)

@Serializable
data class ApiErrorBody(val code: String = "UNKNOWN", val message: String = "", @SerialName("request_id") val requestId: String = "")

class ApiException(val code: String, override val message: String, val httpStatus: Int) : Exception(message)
