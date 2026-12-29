package com.healthcare.family.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.healthcare.core.network.BindingDto
import com.healthcare.family.data.DayDose
import com.healthcare.family.data.DoseStatus
import com.healthcare.family.data.ElderData
import com.healthcare.family.data.FamilyCalc
import com.healthcare.family.data.MemberData
import com.healthcare.family.data.SyncMed
import java.time.LocalDate
import java.time.temporal.ChronoUnit

val FBlue = Color(0xFF1B5E9E)
val FBlueLight = Color(0xFFE6F0FA)
val FGreen = Color(0xFF0B6E4F)
val FGreenLight = Color(0xFFE3F3EC)
val FRed = Color(0xFFB3261E)
val FRedLight = Color(0xFFFCE8E6)
val FAmber = Color(0xFF8A5A00)
val FAmberLight = Color(0xFFFFF4D6)
val FBg = Color(0xFFF5F7FA)

private val conditionNames = mapOf(
    "hypertension" to "高血压", "diabetes_t2" to "2 型糖尿病", "hyperlipidemia" to "高脂血症",
    "gout" to "高尿酸/痛风", "ckd" to "慢性肾脏病", "chd" to "冠心病",
    "osteoporosis" to "骨质疏松", "obesity" to "肥胖",
)

@Composable
fun FamilyCard(title: String? = null, background: Color = Color.White, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = background),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!title.isNullOrBlank()) Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun FPill(text: String, bg: Color, fg: Color) {
    Box(Modifier.background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun FPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = FBlue) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White, disabledContainerColor = Color(0xFFD0D5DD)),
    ) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun FOutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = FBlue) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(14.dp),
    ) { Text(text, color = if (enabled) color else Color.Gray, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun FBack(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack, modifier = Modifier.height(48.dp)) {
            Text("← 返回", fontSize = 17.sp, color = FBlue, fontWeight = FontWeight.Bold)
        }
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun HomeScreen(vm: FamilyViewModel, onScan: () -> Unit, onOpenElder: (String, String) -> Unit) {
    val bindings by vm.bindings.collectAsStateWithLifecycle()
    val elders by vm.elders.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().background(FBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("健康关爱 · 家属端", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("扫码绑定后，随时了解长辈的服药、复查和余药情况。", fontSize = 15.sp, color = Color(0xFF555555))
        toast?.let {
            Card(colors = CardDefaults.cardColors(containerColor = FGreenLight), modifier = Modifier.fillMaxWidth().clickable { vm.consumeToast() }) {
                Text(it, Modifier.padding(12.dp), color = FGreen, fontSize = 15.sp)
            }
        }
        error?.let { Text(it + "（下拉刷新重试）", color = FAmber, fontSize = 14.sp) }
        if (loading && bindings.isEmpty()) Text("正在加载…", fontSize = 15.sp, color = Color(0xFF666666))

        if (bindings.isEmpty() && !loading) {
            FamilyCard {
                Text("还没有绑定长辈", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("请让长辈打开“健康关爱”App，进入“我的 → 家属查看 → 生成绑定二维码”，然后用下面的按钮扫码。", fontSize = 15.sp, color = Color(0xFF555555))
                FPrimaryButton("＋ 扫码绑定长辈", onClick = onScan)
            }
        }
        Text("每次绑定对应一台长辈端设备，绑定一次即可查看该设备上全部成员（如爸爸、妈妈）的数据。", fontSize = 13.sp, color = Color(0xFF777777))
        bindings.forEach { b ->
            val data = elders[b.counterpartId]
            if (b.status == "pending" || data == null) {
                ElderCard(b, data, null, onClick = { onOpenElder(b.counterpartId, "") })
            } else {
                data.members.forEach { m -> ElderCard(b, data, m, onClick = { onOpenElder(b.counterpartId, m.userId) }) }
            }
        }
        if (bindings.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            FPrimaryButton("＋ 扫码绑定另一位长辈", onClick = onScan)
            FOutlineButton("刷新全部", onClick = { vm.refreshFromHome() }, enabled = !loading)
        }
        Text("后台每 15 分钟自动更新一次；打开应用会立即刷新。如手机限制了后台运行，可在系统设置中允许本应用自启动和后台运行。", fontSize = 13.sp, color = Color(0xFF777777), modifier = Modifier.padding(vertical = 10.dp))
    }
}

@Composable
private fun ElderCard(b: BindingDto, data: ElderData?, member: MemberData?, onClick: () -> Unit) {
    val name = member?.displayName ?: data?.profiles?.firstOrNull()?.name ?: b.counterpartName.ifBlank { "长辈设备" }
    FamilyCard(background = Color.White) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (member != null) {
                    Box(Modifier.size(46.dp).background(FBlueLight, RoundedCornerShape(23.dp)), contentAlignment = Alignment.Center) {
                        Text(member.avatar, fontSize = 26.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    if (member?.profile?.relation?.isNotBlank() == true) Text(member.profile.relation, fontSize = 13.sp, color = Color(0xFF777777))
                }
                if (b.status == "pending") FPill("等待长辈确认", FAmberLight, FAmber)
            }
            if (b.status == "pending") {
                Text("已扫描二维码，需要长辈在手机上点击“允许”后即可查看数据。", fontSize = 14.sp, color = FAmber)
            } else if (member != null) {
                val doses = FamilyCalc.todayDoses(member)
                val taken = doses.count { it.status == DoseStatus.TAKEN || it.status == DoseStatus.LATE }
                val missed = doses.count { it.status == DoseStatus.MISSED }
                Text("今日用药：已服 $taken / ${doses.size} 次" + if (missed > 0) " · 可能漏服 $missed 次" else "", fontSize = 16.sp, color = if (missed > 0) FRed else Color(0xFF333333), fontWeight = FontWeight.SemiBold)
                if (member.shared.shareMeds) {
                    val a7 = FamilyCalc.adherence(member, 7)
                    Text("近 7 天按时服药率：${a7?.let { "$it%" } ?: "暂无记录"}", fontSize = 15.sp, color = Color(0xFF444444))
                }
                if (member.shared.shareFollowups) {
                    val zone = FamilyCalc.zone(member)
                    val fus = FamilyCalc.upcomingFollowups(member, zone, 30)
                    if (fus.isNotEmpty()) Text("即将复查：${fus.first().title}（${fus.first().dueDate}）", fontSize = 15.sp, color = FAmber)
                }
                if (member.shared.shareMeds && member.shared.shareStock) {
                    val low = FamilyCalc.lowStock(member)
                    if (low.isNotEmpty()) Text("余药不足：${low.joinToString("、") { it.first.name }}", fontSize = 15.sp, color = FAmber)
                }
                Text("数据更新于 ${FamilyCalc.formatTime(data?.refreshedAt ?: 0L, java.time.ZoneId.systemDefault())}", fontSize = 13.sp, color = Color(0xFF888888))
            }
        }
    }
}

@Composable
fun DetailScreen(vm: FamilyViewModel, elderId: String, initialUserId: String, onBack: () -> Unit) {
    val elders by vm.elders.collectAsStateWithLifecycle()
    val bindings by vm.bindings.collectAsStateWithLifecycle()
    val detailLoading by vm.detailLoading.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val data = elders[elderId]
    val binding = bindings.firstOrNull { it.counterpartId == elderId }
    var confirmUnbind by remember { mutableStateOf(false) }
    var selectedUserId by remember(elderId) { mutableStateOf(initialUserId) }
    val member = data?.members?.firstOrNull { it.userId == selectedUserId } ?: data?.members?.firstOrNull()
    val displayName = member?.displayName ?: binding?.counterpartName?.ifBlank { null } ?: "长辈"
    LaunchedEffect(elderId, binding?.status) {
        if (binding == null || binding.status == "active") vm.refreshElder(elderId)
    }

    Column(
        Modifier.fillMaxSize().background(FBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FBack("长辈健康详情", onBack)
        if (detailLoading) Text("正在刷新…", fontSize = 14.sp, color = Color(0xFF666666))
        toast?.let {
            Card(colors = CardDefaults.cardColors(containerColor = FGreenLight), modifier = Modifier.fillMaxWidth().clickable { vm.consumeToast() }) {
                Text(it, Modifier.padding(12.dp), color = FGreen, fontSize = 15.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(displayName, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.refreshElder(elderId) }, enabled = !detailLoading) { Text("刷新", fontSize = 16.sp, color = FBlue) }
        }
        if (data != null && data.members.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                data.members.forEach { m ->
                    val chosen = m.userId == member?.userId
                    Row(
                        Modifier.background(if (chosen) FBlue else Color.White, RoundedCornerShape(20.dp)).clickable { selectedUserId = m.userId }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(m.avatar, fontSize = 20.sp)
                        Spacer(Modifier.width(6.dp))
                        Text(m.displayName, fontSize = 15.sp, color = if (chosen) Color.White else Color(0xFF333333), fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        if (binding?.status == "pending") {
            FamilyCard(title = "等待长辈确认", background = FAmberLight) {
                Text("请长辈打开“健康关爱”App → 我的 → 家属查看，在“等待您确认的绑定”中点击“允许”。", fontSize = 15.sp, color = FAmber)
            }
            return@Column
        }
        if (data == null || member == null) {
            FamilyCard { Text("暂无可显示的数据。请检查网络后点击刷新，或确认长辈仍在共享数据。", fontSize = 15.sp) }
            return@Column
        }
        if (!data.shared.shareMeds && !data.shared.shareFollowups && !data.shared.shareProfile) {
            FamilyCard(title = "长辈暂未共享内容", background = FAmberLight) {
                Text("长辈关闭了全部共享开关。可以提醒长辈在“家属查看 → 共享哪些内容”中开启。", fontSize = 15.sp, color = FAmber)
            }
        }
        val zone = FamilyCalc.zone(member)

        // today's doses
        if (member.shared.shareMeds) {
            val doses = FamilyCalc.todayDoses(member)
            FamilyCard(title = "今日用药") {
                if (doses.isEmpty()) Text("今天没有需要服药的安排。", fontSize = 15.sp, color = Color(0xFF666666))
                doses.forEach { d -> DoseRow(d) }
            }
            val a7 = FamilyCalc.adherence(member, 7)
            val a30 = FamilyCalc.adherence(member, 30)
            FamilyCard(title = "按时服药率") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AdherenceBox("近 7 天", a7, Modifier.weight(1f))
                    AdherenceBox("近 30 天", a30, Modifier.weight(1f))
                }
                Text("按长辈本地时间的计划服药时间统计；“可能漏服”表示超过宽限期仍未打卡。", fontSize = 13.sp, color = Color(0xFF777777))
            }
            val low = FamilyCalc.lowStock(member)
            if (member.shared.shareStock) {
                FamilyCard(title = "余药提醒", background = if (low.isEmpty()) Color.White else FAmberLight) {
                    if (low.isEmpty()) Text("目前没有余药不足的药品。", fontSize = 15.sp, color = Color(0xFF666666))
                    else low.forEach { (m, days) -> Text("• ${m.name}：剩余约 $days 天（余 ${m.stockQty}）", fontSize = 16.sp, color = FAmber) }
                }
            }
            FamilyCard(title = "当前药单（${member.meds.size} 种）") {
                if (member.meds.isEmpty()) Text("没有在服药物。", fontSize = 15.sp, color = Color(0xFF666666))
                member.meds.forEach { m ->
                    val times = member.schedules.filter { it.medicationId == m.id }.joinToString("、") { it.timeOfDay }
                    Column {
                        Text(m.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOfNotNull(
                                m.dose.takeIf { it.isNotBlank() }?.let { "每次 $it" },
                                m.mealRelation.takeIf { it.isNotBlank() && it != "不限" },
                                times.takeIf { it.isNotBlank() }?.let { "提醒：$it" },
                                m.spec.takeIf { it.isNotBlank() }?.let { "规格 $it" },
                            ).joinToString(" · "),
                            fontSize = 14.sp, color = Color(0xFF555555),
                        )
                    }
                }
            }
        }

        // followups
        if (member.shared.shareFollowups) {
            FamilyCard(title = "复查安排") {
                val pending = member.followups.filter { !it.done }
                if (pending.isEmpty()) Text("没有待完成的复查安排。", fontSize = 15.sp, color = Color(0xFF666666))
                pending.forEach { f ->
                    val days = runCatching { ChronoUnit.DAYS.between(LocalDate.now(zone), LocalDate.parse(f.dueDate)) }.getOrNull()
                    val due = when {
                        days == null -> ""
                        days < 0 -> "已过期 ${-days} 天"
                        days == 0L -> "就是今天"
                        else -> "还有 $days 天"
                    }
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(f.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("${f.dueDate} · $due" + if (f.dept.isNotBlank()) " · ${f.dept}" else "" + if (f.hospital.isNotBlank()) " · ${f.hospital}" else "", fontSize = 15.sp, color = if (days != null && days <= 3) FRed else Color(0xFF444444))
                        if (f.note.isNotBlank()) Text(f.note, fontSize = 14.sp, color = Color(0xFF666666))
                    }
                }
                val doneCount = member.followups.count { it.done }
                if (doneCount > 0) Text("已完成复查 $doneCount 项", fontSize = 13.sp, color = Color(0xFF777777))
            }
        }

        // profile
        if (member.shared.shareProfile && member.profile != null) {
            val p = member.profile
            FamilyCard(title = "基本档案") {
                if (p.name.isNotBlank()) Text("称呼：${p.name}", fontSize = 16.sp)
                p.birthYear?.let { Text("出生年份：$it", fontSize = 16.sp) }
                if (p.conditions.isNotBlank()) {
                    Text("慢病：${p.conditions.split(',').map { conditionNames[it.trim()] ?: it.trim() }.joinToString("、")}", fontSize = 16.sp)
                }
                if (p.allergies.isNotBlank()) Text("过敏/忌口：${p.allergies}", fontSize = 16.sp)
            }
        }

        Spacer(Modifier.height(4.dp))
        FOutlineButton("刷新数据", onClick = { vm.refreshElder(elderId) }, enabled = !detailLoading)
        FOutlineButton("解除绑定", onClick = { confirmUnbind = true }, color = FRed)
        Text("数据更新于 ${FamilyCalc.formatTime(data.refreshedAt, java.time.ZoneId.systemDefault())}。本应用仅用于健康管理，不构成医疗建议。", fontSize = 13.sp, color = Color(0xFF777777), modifier = Modifier.padding(vertical = 10.dp))
    }

    if (confirmUnbind && binding != null) {
        AlertDialog(
            onDismissRequest = { confirmUnbind = false },
            title = { Text("解除与「$displayName」的绑定？") },
            text = { Text("解除后本机将清除该长辈的缓存数据，再次查看需要重新扫码。") },
            confirmButton = { TextButton(onClick = { confirmUnbind = false; vm.unbind(binding) { onBack() } }) { Text("解除绑定", color = FRed, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmUnbind = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun DoseRow(d: DayDose) {
    val (bg, fg) = when (d.status) {
        DoseStatus.TAKEN, DoseStatus.LATE -> FGreenLight to FGreen
        DoseStatus.MISSED -> FRedLight to FRed
        DoseStatus.SKIPPED -> Color(0xFFEEEEEE) to Color(0xFF555555)
        DoseStatus.PENDING -> FBlueLight to FBlue
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(d.schedule.timeOfDay, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = fg, modifier = Modifier.width(58.dp))
        Column(Modifier.weight(1f)) {
            Text(d.med.name + if (d.med.dose.isNotBlank()) " ${d.med.dose}" else "", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (d.med.mealRelation.isNotBlank() && d.med.mealRelation != "不限") Text(d.med.mealRelation, fontSize = 13.sp, color = Color(0xFF777777))
        }
        FPill(if (d.status == DoseStatus.MISSED) "⚠ 可能漏服" else d.status.label, bg, fg)
    }
}

@Composable
private fun AdherenceBox(label: String, value: Int?, modifier: Modifier = Modifier) {
    Column(modifier.background(FBlueLight, RoundedCornerShape(12.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 14.sp, color = Color(0xFF444444))
        Text(if (value == null) "—" else "$value%", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = FBlue)
    }
}

// ---------------- Scan / bind ----------------

data class ParsedQr(val baseUrl: String, val code: String)

fun parseBindQr(raw: String): ParsedQr? {
    return runCatching {
        val uri = Uri.parse(raw.trim())
        if (uri.scheme != "healthcare" || uri.host != "bind") return null
        val s = uri.getQueryParameter("s")?.trim()?.trimEnd('/')
        val c = uri.getQueryParameter("c")?.trim()
        if (s.isNullOrBlank() || c.isNullOrBlank()) null else ParsedQr(s, c)
    }.getOrNull()
}

@Composable
fun ScanScreen(vm: FamilyViewModel, onBack: () -> Unit, onBound: () -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> hasCamera = granted }
    var pending by remember { mutableStateOf<ParsedQr?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    var manualBase by remember { mutableStateOf("https://s.galaxyrover.com/healthcare") }
    var manualCode by remember { mutableStateOf("") }

    fun bind(p: ParsedQr) {
        busy = true
        message = ""
        vm.bind(p.baseUrl, p.code) { ok, msg ->
            busy = false
            message = msg
            if (ok) onBound()
        }
    }

    Column(
        Modifier.fillMaxSize().background(FBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FBack("扫码绑定长辈", onBack)
        Text("将长辈手机上“家属查看”页面里的二维码放入框内，即可自动识别。", fontSize = 15.sp, color = Color(0xFF555555))
        if (pending == null) {
            if (!hasCamera) {
                FamilyCard {
                    Text("需要相机权限才能扫描二维码。", fontSize = 16.sp)
                    FPrimaryButton("允许使用相机", onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) })
                }
            } else {
                Box(Modifier.fillMaxWidth().height(320.dp).background(Color.Black, RoundedCornerShape(16.dp))) {
                    QrCamera(active = pending == null) { raw ->
                        if (pending == null) {
                            val parsed = parseBindQr(raw)
                            if (parsed != null) pending = parsed
                        }
                    }
                }
                Text("没有反应？请让长辈重新生成二维码（10 分钟内有效），或改用下方手动输入。", fontSize = 13.sp, color = Color(0xFF777777))
            }
        }
        pending?.let { p ->
            FamilyCard(title = "确认绑定", background = FAmberLight) {
                Text("扫码成功。绑定后可以查看长辈共享的服药、复查和余药情况。", fontSize = 15.sp)
                Text("后台地址：${p.baseUrl}", fontSize = 13.sp, color = Color(0xFF555555))
                Text("绑定码：${p.code.chunked(4).joinToString(" ")}", fontSize = 13.sp, color = Color(0xFF555555))
                FPrimaryButton(if (busy) "正在绑定…" else "确认绑定", enabled = !busy, onClick = { bind(p) })
                FOutlineButton("重新扫描", enabled = !busy, onClick = { pending = null; message = "" })
            }
        }
        if (message.isNotBlank()) Text(message, color = FRed, fontSize = 15.sp)
        if (pending == null) {
            TextButton(onClick = { showManual = !showManual }) { Text(if (showManual) "收起手动输入" else "无法扫码？手动输入绑定码", fontSize = 15.sp, color = FBlue) }
            if (showManual) {
                FamilyCard(title = "手动输入") {
                    OutlinedTextField(manualBase, { manualBase = it }, label = { Text("后台地址（默认 https://s.galaxyrover.com/healthcare）") }, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(manualCode, { manualCode = it }, label = { Text("长辈屏幕上的绑定码") }, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyMedium)
                    FPrimaryButton(if (busy) "正在绑定…" else "绑定", enabled = !busy && manualBase.isNotBlank() && manualCode.isNotBlank(), onClick = { bind(ParsedQr(manualBase.trim().trimEnd('/'), manualCode.trim())) })
                }
            }
        }
        if (message.isNotBlank() && pending == null) Text(message, color = FRed, fontSize = 15.sp)
    }
}

@Composable
private fun QrCamera(active: Boolean, onScanned: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(active, lifecycleOwner) {
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        )
        val executor = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy: ImageProxy ->
                    val media = proxy.image
                    if (media != null) {
                        val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                        scanner.process(image)
                            .addOnSuccessListener { list -> list.firstOrNull()?.rawValue?.let { onScanned(it) } }
                            .addOnCompleteListener { proxy.close() }
                    } else {
                        proxy.close()
                    }
                }
                provider?.unbindAll()
                provider?.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                // Camera unavailable: manual entry remains available.
            }
        }, executor)
        onDispose {
            try { provider?.unbindAll() } catch (_: Exception) {}
            try { scanner.close() } catch (_: Exception) {}
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

@Composable
private fun SpacerH(height: Int = 8) = Spacer(Modifier.height(height.dp))
