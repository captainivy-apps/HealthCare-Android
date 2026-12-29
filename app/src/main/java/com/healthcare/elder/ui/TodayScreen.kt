package com.healthcare.elder.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.healthcare.elder.data.TimeFmt
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
fun TodayScreen(
    vm: ElderViewModel,
    onOpenMeds: () -> Unit,
    onAddMed: () -> Unit,
    onOpenFollowups: () -> Unit,
    onOpenDiet: () -> Unit,
    onOpenSharing: () -> Unit,
    onOpenMembers: () -> Unit = {},
    onOpenReports: () -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val syncText by vm.syncText.collectAsStateWithLifecycle()
    val share by vm.share.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val today = LocalDate.now()
    val dateText = "${today.monthValue}月${today.dayOfMonth}日 ${today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINA)}"

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("今天", style = MaterialTheme.typography.headlineMedium)
                Text(dateText, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            }
            SmallAction("切换成员", onClick = onOpenMembers)
        }
        if (ui.profiles.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ui.profiles.forEach { p ->
                    val selected = p.id == ui.activeUserId
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { vm.switchUser(p.id) }.padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        com.healthcare.elder.ui.MemberAvatar(profile = p, size = 54, selected = selected)
                        Text(p.name, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = if (selected) AppGreenDark else Color(0xFF444444))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onOpenMembers).padding(horizontal = 6.dp, vertical = 4.dp)) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(27.dp)).background(Color(0xFFE6E6E0)), contentAlignment = Alignment.Center) {
                        Text("＋", fontSize = 28.sp, color = Color(0xFF555555))
                    }
                    Text("添加成员", fontSize = 15.sp, color = Color(0xFF555555))
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        if (share.enabled && syncText.isNotBlank()) {
            Text(syncText, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }

        // ---- today's doses ----
        SectionCard(title = "今日用药") {
            if (!ui.loaded) {
                Text("正在加载…")
            } else if (ui.today.isEmpty()) {
                Text("今天还没有服药安排。添加医生开的药，到点会响铃提醒您。", style = MaterialTheme.typography.bodyLarge)
                SpacerH(4)
                BigButton("＋ 添加用药", onClick = onAddMed)
            } else {
                val taken = ui.today.count { it.status == DoseStatus.TAKEN || it.status == DoseStatus.LATE }
                Text("已完成 $taken / ${ui.today.size} 次", style = MaterialTheme.typography.titleMedium, color = AppGreenDark)
                ui.today.forEach { dose ->
                    DoseCard(dose, onTake = { vm.takeDose(dose) }, onSkip = { vm.skipDose(dose) })
                }
                SpacerH(2)
                BigOutlineButton("查看全部药单", onClick = onOpenMeds)
            }
        }

        // ---- adherence ----
        if (ui.today.isNotEmpty() || ui.meds.isNotEmpty()) {
            SectionCard(title = "按时服药情况") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AdherenceBox("近 7 天", ui.adherence7, Modifier.weight(1f))
                    AdherenceBox("近 30 天", ui.adherence30, Modifier.weight(1f))
                }
                Text("按计划时间统计，已服用的记录才计入。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            }
        }

        // ---- low stock ----
        if (ui.lowStock.isNotEmpty()) {
            SectionCard(title = "余药不足，记得开药", background = AppAmberLight) {
                ui.lowStock.forEach { m ->
                    val days = m.stockQty?.let { q -> m.dailyUse?.takeIf { it > 0 }?.let { q / it } } ?: 0.0
                    Text("• ${m.name}：剩余约 ${days.toInt()} 天（${m.stockQty} ${m.spec.ifBlank { "单位" }}）", style = MaterialTheme.typography.bodyLarge)
                }
                BigOutlineButton("查看药单", onClick = onOpenMeds, color = AppAmber)
            }
        }

        // ---- followups ----
        val upcoming = ui.followups.filter { !it.done }.sortedBy { it.dueDate }.take(3)
        SectionCard(title = "复查提醒") {
            if (upcoming.isEmpty()) {
                Text("还没有复查安排。出院或复诊时医生交代的复查，可以记在这里。", style = MaterialTheme.typography.bodyLarge)
            } else {
                upcoming.forEach { f ->
                    val days = runCatching { ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(f.dueDate)) }.getOrDefault(0)
                    val dueText = when {
                        days < 0 -> "已过期 ${-days} 天"
                        days == 0L -> "就是今天"
                        else -> "还有 $days 天"
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.title, style = MaterialTheme.typography.titleMedium)
                            Text("${f.dueDate} · $dueText" + if (f.dept.isNotBlank()) " · ${f.dept}" else "", style = MaterialTheme.typography.bodyMedium, color = if (days <= 3) AppRed else Color(0xFF555555))
                        }
                    }
                    if (f != upcoming.last()) DividerLine()
                }
            }
            SpacerH(2)
            BigOutlineButton("查看 / 添加复查", onClick = onOpenFollowups)
        }

        // ---- quick entry ----
        SectionCard(title = "快捷入口") {
            BigButton("🍚 今天怎么吃", onClick = onOpenDiet)
            SpacerH(4)
            BigOutlineButton("📄 复查报告归档", onClick = onOpenReports)
            SpacerH(4)
            BigOutlineButton("👨‍👩‍👧 家属查看设置", onClick = onOpenSharing)
        }

        SectionCard(background = AppRedLight) {
            Text("紧急情况", style = MaterialTheme.typography.titleLarge, color = AppRed)
            Text("如出现胸痛、呼吸困难、意识不清等，请立即拨打 120。", style = MaterialTheme.typography.bodyMedium)
            BigButton("拨打 120", onClick = {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:120"))
                context.startActivity(intent)
            }, color = AppRed)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AdherenceBox(label: String, value: Int?, modifier: Modifier = Modifier) {
    Column(
        modifier.background(AppGreenLight, RoundedCornerShape(14.dp)).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF444444))
        Text(if (value == null) "—" else "$value%", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = AppGreenDark)
    }
}

@Composable
private fun DoseCard(dose: TodayDose, onTake: () -> Unit, onSkip: () -> Unit) {
    val (bg, fg) = when (dose.status) {
        DoseStatus.TAKEN, DoseStatus.LATE -> AppGreenLight to AppGreenDark
        DoseStatus.MISSED -> AppRedLight to AppRed
        DoseStatus.SKIPPED -> Color(0xFFEDEDED) to Color(0xFF555555)
        DoseStatus.PENDING -> Color(0xFFF4F6F8) to Color(0xFF333333)
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dose.schedule.timeOfDay, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = fg)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(dose.medication.name, style = MaterialTheme.typography.titleLarge)
                    val parts = mutableListOf<String>()
                    if (dose.medication.dose.isNotBlank()) parts += dose.medication.dose
                    parts += dose.medication.mealRelation
                    if (dose.medication.instruction.isNotBlank()) parts += dose.medication.instruction
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                }
                StatusPill(
                    text = when (dose.status) {
                        DoseStatus.MISSED -> "⚠ ${dose.status.label}"
                        DoseStatus.PENDING -> dose.status.label
                        else -> "✓ ${dose.status.label}"
                    },
                    background = Color.White.copy(alpha = 0.75f),
                    foreground = fg,
                )
            }
            if (dose.status == DoseStatus.PENDING || dose.status == DoseStatus.MISSED) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("已服用", onClick = onTake, modifier = Modifier.weight(1.4f))
                    BigOutlineButton("跳过", onClick = onSkip, modifier = Modifier.weight(1f), color = Color(0xFF555555))
                }
            }
            if (dose.status == DoseStatus.MISSED) {
                Text("已超过计划时间，如果已经吃过请点击“已服用”补录。", style = MaterialTheme.typography.bodySmall, color = AppRed)
            }
        }
    }
}
