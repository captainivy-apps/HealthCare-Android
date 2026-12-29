package com.healthcare.elder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.healthcare.elder.data.FollowupEntity
import java.time.LocalDate

@Composable
fun FollowupListScreen(vm: ElderViewModel, onBack: () -> Unit, onAdd: () -> Unit, onOpenReports: () -> Unit = {}) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<FollowupEntity?>(null) }
    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackHeader("复查提醒", onBack)
        BigOutlineButton("📄 复查报告归档（拍照保存化验单）", onClick = onOpenReports)
        val sorted = ui.followups.sortedWith(compareBy<FollowupEntity> { it.done }.thenBy { it.dueDate })
        if (sorted.isEmpty()) {
            Text("还没有复查安排。可以把医生交代的复查项目、日期记在这里，到时间会提前提醒您。", style = MaterialTheme.typography.bodyLarge)
        }
        sorted.forEach { f ->
            SectionCard(background = if (f.done) Color(0xFFF0F0EE) else Color.White) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.title, style = MaterialTheme.typography.titleLarge, color = if (f.done) Color(0xFF666666) else Color(0xFF1B1B1B))
                        Text("${f.dueDate}" + if (f.dept.isNotBlank()) " · ${f.dept}" else "" + if (f.hospital.isNotBlank()) " · ${f.hospital}" else "", style = MaterialTheme.typography.bodyLarge)
                    }
                    if (f.done) StatusPill("已完成", AppGreenLight, AppGreenDark)
                }
                if (f.note.isNotBlank()) Text(f.note, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallAction(if (f.done) "标记为未完成" else "标记为已完成", onClick = { vm.toggleFollowup(f) })
                    SmallAction("删除", onClick = { pendingDelete = f }, color = AppRed)
                }
            }
        }
        SpacerH(6)
        BigButton("＋ 添加复查", onClick = onAdd)
        Spacer(Modifier.height(24.dp))
    }
    pendingDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除复查「${f.title}」？", style = MaterialTheme.typography.titleLarge) },
            confirmButton = {
                TextButton(onClick = { vm.deleteFollowup(f); pendingDelete = null }) {
                    Text("删除", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消", fontSize = 20.sp) } },
        )
    }
}

@Composable
fun AddFollowupScreen(vm: ElderViewModel, onDone: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val templates = ui.content.followupTemplates
    var title by remember { mutableStateOf("") }
    var hospital by remember { mutableStateOf("") }
    var dept by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf(LocalDate.now().plusDays(14).toString()) }
    var advanceDays by remember { mutableStateOf("3") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackHeader("添加复查", onDone)
        Text("常用复查项目（点一下自动填好，可再修改）", style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            templates.forEach { t ->
                FilterChip(
                    selected = title == t.title,
                    onClick = {
                        title = t.title
                        dept = t.dept
                        advanceDays = t.advanceDays.toString()
                        note = t.note
                    },
                    label = { Text(t.title, fontSize = 17.sp) },
                )
            }
        }
        OutlinedTextField(title, { title = it }, label = { Text("复查项目 *", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        VoiceInputButton("🎤 语音输入复查项目", onText = { spoken ->
            title = spoken.take(24)
            if (note.isBlank()) note = "语音原文：$spoken"
        })
        OutlinedTextField(dueDate, { dueDate = it }, label = { Text("复查日期 *（yyyy-MM-dd）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(dept, { dept = it }, label = { Text("科室（选填）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(hospital, { hospital = it }, label = { Text("医院（选填）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(advanceDays, { advanceDays = it.filter { c -> c.isDigit() } }, label = { Text("提前几天提醒（默认 3 天）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(note, { note = it }, label = { Text("注意事项（如空腹、带医保卡）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, color = AppRed, style = MaterialTheme.typography.bodyLarge)
        BigButton("保存复查", enabled = title.isNotBlank(), onClick = {
            val validDate = runCatching { LocalDate.parse(dueDate.trim()) }.isSuccess
            when {
                title.isBlank() -> error = "请填写复查项目"
                !validDate -> error = "日期格式应为 yyyy-MM-dd，例如 2027-01-15"
                else -> vm.addFollowup(
                    title.trim(), hospital.trim(), dept.trim(), dueDate.trim(),
                    advanceDays.toIntOrNull() ?: 3, note.trim(), onDone,
                )
            }
        })
        Spacer(Modifier.height(24.dp))
    }
}
