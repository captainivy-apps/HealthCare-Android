package com.healthcare.elder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.healthcare.elder.data.MedicationEntity
import com.healthcare.elder.data.TimeFmt
import java.time.LocalDate

@Composable
fun BackHeader(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        TextButton(onClick = onBack, modifier = Modifier.height(56.dp)) {
            Text("← 返回", fontSize = 20.sp, color = AppGreen, fontWeight = FontWeight.Bold)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(start = 4.dp))
        trailing?.invoke()
    }
}

@Composable
fun MedicationListScreen(vm: ElderViewModel, onBack: () -> Unit, onAdd: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<MedicationEntity?>(null) }
    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackHeader("我的药单", onBack)
        ui.meds.forEach { med ->
            val times = ui.schedules.filter { it.medicationId == med.id && it.enabled }.map { it.timeOfDay }.sorted()
            SectionCard {
                Text(med.name, style = MaterialTheme.typography.titleLarge)
                if (med.genericName.isNotBlank() && med.genericName != med.name) {
                    Text("通用名：${med.genericName}", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
                }
                val usage = buildList {
                    if (med.dose.isNotBlank()) add("每次 ${med.dose}")
                    add(med.mealRelation)
                    if (med.spec.isNotBlank()) add("规格 ${med.spec}")
                }.joinToString(" · ")
                Text(usage, style = MaterialTheme.typography.bodyLarge)
                if (times.isNotEmpty()) Text("提醒时间：${times.joinToString("、")}", style = MaterialTheme.typography.bodyLarge, color = AppGreenDark)
                if (med.instruction.isNotBlank()) Text("说明：${med.instruction}", style = MaterialTheme.typography.bodyMedium)
                if (med.startDate.isNotBlank() || med.endDate.isNotBlank()) {
                    Text("疗程：${med.startDate.ifBlank { "不限" }} 至 ${med.endDate.ifBlank { "长期" }}", style = MaterialTheme.typography.bodyMedium)
                }
                med.stockQty?.let { q ->
                    val daily = med.dailyUse
                    val remain = if (daily != null && daily > 0) "，约剩 ${(q / daily).toInt()} 天" else ""
                    Text("余药：$q${if (med.spec.isNotBlank()) "（${med.spec}）" else ""}$remain", style = MaterialTheme.typography.bodyMedium)
                }
                if (med.note.isNotBlank()) Text("备注：${med.note}", style = MaterialTheme.typography.bodyMedium)
                SmallAction("删除这个药", onClick = { pendingDelete = med }, color = AppRed)
            }
        }
        if (ui.meds.isEmpty()) {
            Text("还没有药品。点击下方按钮，把医生开的药录进来。", style = MaterialTheme.typography.bodyLarge)
        }
        SpacerH(6)
        BigButton("＋ 添加用药", onClick = onAdd)
        SpacerH(20)
    }
    pendingDelete?.let { med ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("确定删除「${med.name}」吗？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("删除后不再提醒这个药，已有的服药记录仍会保留。", style = MaterialTheme.typography.bodyLarge) },
            confirmButton = {
                TextButton(onClick = { vm.deleteMedication(med); pendingDelete = null }) {
                    Text("删除", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", fontSize = 20.sp) }
            },
        )
    }
}

@Composable
fun AddMedicationScreen(vm: ElderViewModel, onDone: () -> Unit, onOcr: () -> Unit = {}) {
    val ocr by vm.ocrResult.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var generic by remember { mutableStateOf("") }
    var dose by remember { mutableStateOf("") }
    var spec by remember { mutableStateOf("") }
    var times by remember { mutableStateOf("08:00") }
    var meal by remember { mutableStateOf("不限") }
    var instruction by remember { mutableStateOf("") }
    var startDate by remember { mutableStateOf(TimeFmt.today()) }
    var endDate by remember { mutableStateOf("") }
    var stock by remember { mutableStateOf("") }
    var daily by remember { mutableStateOf("") }
    var refill by remember { mutableStateOf("7") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    val meals = listOf("不限", "饭前", "饭后", "随餐", "睡前")
    LaunchedEffect(ocr) {
        val r = ocr ?: return@LaunchedEffect
        if (r.name.isNotBlank()) name = r.name
        if (r.spec.isNotBlank()) spec = r.spec
        if (r.instruction.isNotBlank()) instruction = r.instruction
        hint = "已从药盒识别并填入，请仔细核对药名、规格和用法。"
        vm.setOcrResult(null)
    }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackHeader("添加用药", onDone)
        Text("带 * 的为必填项。只填您知道的即可，不确定的可以留空。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigOutlineButton("📷 拍照识别药盒", onClick = onOcr, modifier = Modifier.weight(1f))
        }
        VoiceInputButton("🎤 语音录入用药（例：氨氯地平片，每天一次，每次一片，早上饭后）", onText = { spoken ->
            val r = com.healthcare.elder.util.VoiceParse.parseMedication(spoken)
            if (r.name.isNotBlank()) name = r.name
            if (r.dose.isNotBlank()) dose = r.dose
            if (r.times.isNotEmpty()) times = r.times.joinToString(",")
            if (r.mealRelation != "不限" || meal == "不限") meal = r.mealRelation
            hint = "听到的内容：$spoken"
        })
        if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = AppGreenDark)
        OutlinedTextField(name, { name = it }, label = { Text("药品名称 *", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(generic, { generic = it }, label = { Text("通用名（选填，药盒上小字）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(dose, { dose = it }, label = { Text("每次剂量（如 1片、半片、10mg）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(spec, { spec = it }, label = { Text("规格（如 5mg/片）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(times, { times = it }, label = { Text("提醒时间 *（如 08:00,20:00）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        Text("与进餐的关系", style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            meals.forEach { m ->
                FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(m, fontSize = 17.sp) })
            }
        }
        OutlinedTextField(instruction, { instruction = it }, label = { Text("用法说明（选填，如 整片吞服）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(startDate, { startDate = it }, label = { Text("开始日期（yyyy-MM-dd）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(endDate, { endDate = it }, label = { Text("结束日期（长期吃可留空）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(stock, { stock = it.filter { c -> c.isDigit() } }, label = { Text("现在还剩多少（选填，填数字）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(daily, { daily = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("每天用多少（选填，如 1 或 0.5）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(refill, { refill = it.filter { c -> c.isDigit() } }, label = { Text("剩余不足几天提醒开药", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(note, { note = it }, label = { Text("备注（选填）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, color = AppRed, style = MaterialTheme.typography.bodyLarge)
        SpacerH(4)
        BigButton("保存并开始提醒", enabled = name.isNotBlank(), onClick = {
            val parsed = parseTimes(times)
            when {
                name.isBlank() -> error = "请填写药品名称"
                parsed.isEmpty() -> error = "请填写提醒时间，格式如 08:00,20:00"
                startDate.isNotBlank() && !isValidDate(startDate) -> error = "开始日期格式应为 yyyy-MM-dd"
                endDate.isNotBlank() && !isValidDate(endDate) -> error = "结束日期格式应为 yyyy-MM-dd"
                endDate.isNotBlank() && endDate < startDate -> error = "结束日期不能早于开始日期"
                else -> {
                    vm.addMedication(
                        name = name.trim(), genericName = generic.trim(), spec = spec.trim(), dose = dose.trim(),
                        mealRelation = meal, instruction = instruction.trim(), times = parsed,
                        startDate = if (startDate.isBlank()) LocalDate.now().toString() else startDate.trim(),
                        endDate = endDate.trim(),
                        stockQty = stock.toIntOrNull(), dailyUse = daily.toDoubleOrNull(),
                        refillThreshold = refill.toIntOrNull() ?: 7, note = note.trim(), onDone = onDone,
                    )
                }
            }
        })
        Spacer(Modifier.height(24.dp))
    }
}

private fun parseTimes(raw: String): List<String> {
    val out = mutableListOf<String>()
    raw.split(',', '，', ';', '；', ' ', '、').forEach { token ->
        val t = token.trim()
        if (t.isEmpty()) return@forEach
        val m = Regex("^(\\d{1,2})[:：.](\\d{2})$").matchEntire(t) ?: return@forEach
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h in 0..23 && min in 0..59) out += "%02d:%02d".format(h, min)
    }
    return out.distinct().sorted()
}

private fun isValidDate(s: String): Boolean = runCatching { LocalDate.parse(s.trim()) }.isSuccess
