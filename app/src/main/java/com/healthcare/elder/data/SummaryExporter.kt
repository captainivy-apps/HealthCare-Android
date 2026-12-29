package com.healthcare.elder.data

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Generates a printable one-member visit summary PDF (offline, no network). */
object SummaryExporter {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40
    private const val TEXT_W = PAGE_W - MARGIN * 2

    fun exportPdf(
        context: Context,
        profile: ProfileEntity,
        meds: List<MedicationEntity>,
        schedules: List<ScheduleEntity>,
        logs: List<MedicationLogEntity>,
        followups: List<FollowupEntity>,
        reports: List<ReportEntity>,
        conditionNames: Map<String, String>,
    ): File {
        val doc = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(11, 110, 79); textSize = 20f; isFakeBoldText = true }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 94, 158); textSize = 14f; isFakeBoldText = true }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(100, 100, 100); textSize = 9f }

        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        var canvas: Canvas = page.canvas
        var y = MARGIN + 14f

        fun newPage() {
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            canvas = page.canvas
            y = MARGIN + 14f
        }

        fun drawText(p: Paint, text: String, lineHeight: Float = p.textSize * 1.5f, indent: Int = 0) {
            val maxWidth = TEXT_W - indent
            val paragraphs = text.split('\n')
            for (para in paragraphs) {
                if (para.isEmpty()) { y += lineHeight * 0.6f; continue }
                var remaining = para
                while (remaining.isNotEmpty()) {
                    if (y > PAGE_H - MARGIN) newPage()
                    val count = p.breakText(remaining, true, maxWidth.toFloat(), null).coerceAtLeast(1)
                    canvas.drawText(remaining.substring(0, count), (MARGIN + indent).toFloat(), y, p)
                    remaining = remaining.substring(count)
                    y += lineHeight
                }
            }
        }

        fun section(title: String) { y += 8f; drawText(sectionPaint, "■ $title", 20f) }

        val today = LocalDate.now().toString()
        drawText(titlePaint, "就诊摘要", 28f)
        drawText(small, "生成日期：$today    健康关爱 App 导出", 14f)

        section("基本信息")
        val conditions = profile.conditionsCsv.split(',').filter { it.isNotBlank() }.map { conditionNames[it] ?: it }
        drawText(body, "称呼：${profile.name}    关系：${profile.relation.ifBlank { "本人" }}")
        drawText(body, "性别：${profile.sex.ifBlank { "未填写" }}    出生年份：${profile.birthYear ?: "未填写"}")
        drawText(body, "慢病：${conditions.joinToString("、").ifBlank { "未填写" }}")
        drawText(body, "过敏/忌口：${profile.allergies.ifBlank { "未填写" }}")

        section("当前用药（${meds.size} 种）")
        if (meds.isEmpty()) drawText(body, "暂无记录")
        meds.forEach { m ->
            val times = schedules.filter { it.medicationId == m.id && it.enabled }.map { it.timeOfDay }.sorted().joinToString("、")
            val parts = buildList {
                add(m.name + if (m.genericName.isNotBlank() && m.genericName != m.name) "（${m.genericName}）" else "")
                if (m.dose.isNotBlank()) add("每次 ${m.dose}")
                if (m.spec.isNotBlank()) add("规格 ${m.spec}")
                if (m.mealRelation.isNotBlank()) add(m.mealRelation)
                if (times.isNotBlank()) add("时间 $times")
                if (m.startDate.isNotBlank()) add("自 ${m.startDate}")
                if (m.endDate.isNotBlank()) add("至 ${m.endDate}")
            }
            drawText(body, "• " + parts.joinToString("，"))
            if (m.instruction.isNotBlank()) drawText(body, "  说明：${m.instruction}", indent = 10)
            if (m.note.isNotBlank()) drawText(body, "  备注：${m.note}", indent = 10)
        }

        section("近 30 天服药情况")
        val zone = java.time.ZoneId.systemDefault()
        val logsById = logs.associateBy { it.id }
        val activeSchedules = schedules.filter { s -> meds.any { it.id == s.medicationId } && s.enabled }
        var planned = 0
        var taken = 0
        val statusCounts = mutableMapOf<String, Int>()
        val todayDate = LocalDate.now()
        for (d in 0 until 30) {
            val date = todayDate.minusDays(d.toLong()).toString()
            for (s in activeSchedules) {
                val plannedAt = TimeFmt.plannedAt(date, s.timeOfDay)
                if (plannedAt > System.currentTimeMillis()) continue
                planned++
                val log = logsById["${s.id}:$date:${s.timeOfDay}"]
                if (log != null) {
                    statusCounts[log.status] = (statusCounts[log.status] ?: 0) + 1
                    if (log.status == "TAKEN" || log.status == "LATE") taken++
                } else {
                    statusCounts["MISSED"] = (statusCounts["MISSED"] ?: 0) + 1
                }
            }
        }
        val rate = if (planned == 0) "暂无计划记录" else "$taken / $planned 次（${taken * 100 / planned}%）"
        drawText(body, "计划服药：$planned 次，按时/延迟服用：$taken 次，依从率：$rate")
        drawText(body, "明细：已服 ${statusCounts["TAKEN"] ?: 0}，延迟 ${statusCounts["LATE"] ?: 0}，跳过 ${statusCounts["SKIPPED"] ?: 0}，可能漏服 ${statusCounts["MISSED"] ?: 0}")

        section("近 7 天服药明细")
        var printed = 0
        for (d in 0 until 7) {
            val date = todayDate.minusDays(d.toLong()).toString()
            for (s in activeSchedules) {
                val med = meds.firstOrNull { it.id == s.medicationId } ?: continue
                val plannedAt = TimeFmt.plannedAt(date, s.timeOfDay)
                if (plannedAt > System.currentTimeMillis()) continue
                val log = logsById["${s.id}:$date:${s.timeOfDay}"]
                val status = if (log == null) "可能漏服" else when (log.status) { "TAKEN" -> "已服"; "LATE" -> "延迟服用"; "SKIPPED" -> "跳过"; else -> log.status }
                drawText(body, "$date ${s.timeOfDay}  ${med.name}${if (med.dose.isNotBlank()) " ${med.dose}" else ""} —— $status")
                printed++
            }
        }
        if (printed == 0) drawText(body, "暂无记录")

        section("复查安排")
        val pending = followups.filter { !it.done }.sortedBy { it.dueDate }
        if (pending.isEmpty()) drawText(body, "暂无待完成复查")
        pending.forEach { f ->
            drawText(body, "• ${f.dueDate}  ${f.title}" + if (f.dept.isNotBlank()) "（${f.dept}）" else "" + if (f.hospital.isNotBlank()) " · ${f.hospital}" else "")
            if (f.note.isNotBlank()) drawText(body, "  注意：${f.note}", indent = 10)
        }

        section("复查报告归档（${reports.size} 份）")
        if (reports.isEmpty()) drawText(body, "暂无归档报告")
        reports.forEach { r ->
            drawText(body, "• ${r.examDate}  ${r.title}" + if (r.hospital.isNotBlank()) " · ${r.hospital}" else "" + if (r.photoPath.isNotBlank()) "（含照片）" else "")
            if (r.note.isNotBlank()) drawText(body, "  备注：${r.note}", indent = 10)
        }

        y += 14f
        drawText(small, "本摘要由健康关爱 App 根据用户自行记录生成，仅供就诊参考，不构成医疗诊断或用药建议。用药调整请咨询医生或药师。")
        drawText(small, "生成时间：${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}")

        doc.finishPage(page)
        val dir = File(context.cacheDir, "summary").apply { mkdirs() }
        val safeName = profile.name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").ifBlank { "member" }
        val file = File(dir, "就诊摘要_${safeName}_$today.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun sharePdf(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "就诊摘要")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享或打印就诊摘要"))
    }
}
