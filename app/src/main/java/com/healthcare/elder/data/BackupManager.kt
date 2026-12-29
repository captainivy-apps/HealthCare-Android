package com.healthcare.elder.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val profiles: List<ProfileEntity> = emptyList(),
    val medications: List<MedicationEntity> = emptyList(),
    val schedules: List<ScheduleEntity> = emptyList(),
    val logs: List<MedicationLogEntity> = emptyList(),
    val followups: List<FollowupEntity> = emptyList(),
    val reports: List<ReportEntity> = emptyList(),
    /** reportId -> base64 of the archived photo (empty when none). */
    val photos: Map<String, String> = emptyMap(),
)

/**
 * Encrypted local backup for changing phones or reinstalling.
 *
 * File format: "HCBK1" (5 bytes) + salt (16) + iv (12) + AES-256-GCM ciphertext.
 * Key = PBKDF2-HMAC-SHA256(passphrase, salt, 120_000 iterations, 256 bit).
 * The backup never contains the device private key or cloud credentials; after
 * restoring on a new phone the elder shows a new QR code to re-bind family.
 */
class BackupManager(private val context: Context, private val db: AppDatabase) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val magic = "HCBK1".toByteArray(Charsets.US_ASCII)

    fun backupFileName(): String {
        val d = java.time.LocalDate.now().toString().replace("-", "")
        return "healthcare-backup-$d.hcbak"
    }

    suspend fun exportTo(uri: Uri, passphrase: String) {
        val payload = collect()
        val plain = json.encodeToString(BackupPayload.serializer(), payload).toByteArray(Charsets.UTF_8)
        val bytes = encrypt(plain, passphrase)
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法写入所选文件")
    }

    suspend fun importFrom(uri: Uri, passphrase: String): BackupPayload {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法读取所选文件")
        val plain = decrypt(bytes, passphrase)
        val payload = runCatching { json.decodeFromString(BackupPayload.serializer(), String(plain, Charsets.UTF_8)) }
            .getOrElse { error("备份文件内容无法识别") }
        if (payload.version != 1) error("不支持的备份版本")
        val backup = payload
        db.withTransaction {
            db.profileDao().clear()
            db.medicationDao().clear()
            db.scheduleDao().clear()
            db.logDao().clear()
            db.followupDao().clear()
            db.reportDao().clear()
            backup.profiles.forEach { db.profileDao().upsert(it) }
            backup.medications.forEach { db.medicationDao().upsert(it) }
            backup.schedules.forEach { db.scheduleDao().upsert(it) }
            backup.logs.forEach { db.logDao().upsert(it) }
            backup.followups.forEach { db.followupDao().upsert(it) }
            backup.reports.forEach { r ->
                val photo = backup.photos[r.id]
                val dir = File(context.filesDir, "reports").apply { mkdirs() }
                val path = if (!photo.isNullOrBlank()) {
                    val f = File(dir, "${r.id}.jpg")
                    runCatching { f.writeBytes(Base64.decode(photo, Base64.NO_WRAP)) }
                    f.absolutePath
                } else ""
                db.reportDao().upsert(r.copy(photoPath = path))
            }
        }
        return payload
    }

    private suspend fun collect(): BackupPayload {
        val reports = db.reportDao().getAll().filter { !it.deleted }
        val photos = mutableMapOf<String, String>()
        reports.forEach { r ->
            if (r.photoPath.isNotBlank()) {
                val f = File(r.photoPath)
                if (f.exists() && f.length() < 8 * 1024 * 1024) {
                    photos[r.id] = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                }
            }
        }
        return BackupPayload(
            profiles = db.profileDao().getAll().filter { !it.deleted },
            medications = db.medicationDao().getAll().filter { !it.deleted },
            schedules = db.scheduleDao().getAll().filter { !it.deleted },
            logs = db.logDao().getAll().filter { !it.deleted },
            followups = db.followupDao().getAll().filter { !it.deleted },
            reports = reports,
            photos = photos,
        )
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 120_000, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    private fun encrypt(plain: ByteArray, passphrase: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain)
        val out = ByteArrayOutputStream()
        out.write(magic); out.write(salt); out.write(iv); out.write(ct)
        return out.toByteArray()
    }

    private fun decrypt(bytes: ByteArray, passphrase: String): ByteArray {
        if (bytes.size < magic.size + 16 + 12 + 16 || !bytes.copyOfRange(0, magic.size).contentEquals(magic)) {
            error("这不是有效的健康关爱加密备份文件")
        }
        val salt = bytes.copyOfRange(magic.size, magic.size + 16)
        val iv = bytes.copyOfRange(magic.size + 16, magic.size + 28)
        val ct = bytes.copyOfRange(magic.size + 28, bytes.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
            cipher.doFinal(ct)
        } catch (e: Exception) {
            error("密码不正确或备份文件已损坏")
        }
    }
}
