package com.healthcare.elder.ui

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.horizontalScroll
import com.healthcare.elder.data.SummaryExporter
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.healthcare.elder.BuildConfig

@Composable
fun MineScreen(vm: ElderViewModel, onOpenSharing: () -> Unit, onOpenMembers: () -> Unit = {}, onOpenReports: () -> Unit = {}, onOpenBackup: () -> Unit = {}, onOpenOcr: (() -> Unit)? = null) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val fontScale by vm.fontScale.collectAsStateWithLifecycle()
    val share by vm.share.collectAsStateWithLifecycle()
    val syncText by vm.syncText.collectAsStateWithLifecycle()
    val serverUrl by vm.serverUrl.collectAsStateWithLifecycle()
    val vmMessage by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val profile = ui.activeProfile
    var exportMsg by remember { mutableStateOf("") }
    // Intentionally never pre-filled from the saved/default value: the user types
    // the server address themselves each time they configure or change it.
    var serverInput by rememberSaveable { mutableStateOf("") }

    var nickname by rememberSaveable { mutableStateOf("") }
    var birthYear by rememberSaveable { mutableStateOf("") }
    var sex by rememberSaveable { mutableStateOf("") }
    var allergies by rememberSaveable { mutableStateOf("") }
    var savedMsg by remember { mutableStateOf("") }
    LaunchedEffect(profile?.id, profile?.version) {
        if (profile != null) {
            nickname = profile.name
            birthYear = profile.birthYear?.toString() ?: ""
            sex = profile.sex
            allergies = profile.allergies
        }
    }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ScreenTitle("我的", "当前成员：${profile?.avatar ?: ""} ${profile?.name ?: ""}")
        SectionCard(title = "家庭成员（多人使用）") {
            Text("一台手机可以同时管理爸爸、妈妈等家人的用药和复查，切换成员后各自记录互不混淆。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ui.profiles.forEach { p ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { vm.switchUser(p.id); savedMsg = "" }) {
                        MemberAvatar(p, 52, selected = p.id == ui.activeUserId)
                        Text(p.name, fontSize = 16.sp, fontWeight = if (p.id == ui.activeUserId) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            BigOutlineButton("管理家庭成员（添加 / 删除 / 头像）", onClick = onOpenMembers)
        }

        SectionCard(title = "就诊与资料") {
            Text("把当前成员（${profile?.name ?: "我"}）的用药、复查和报告整理成一页 PDF，就诊时递给医生看，或分享给家人。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            if (exportMsg.isNotBlank()) Text(exportMsg, style = MaterialTheme.typography.bodyMedium, color = AppGreenDark)
            BigButton("导出就诊摘要（PDF）", onClick = {
                vm.exportSummary(onReady = { file ->
                    exportMsg = "已生成：${file.name}"
                    SummaryExporter.sharePdf(context, file)
                }, onError = { exportMsg = "导出失败：$it" })
            })
            SpacerH(4)
            BigOutlineButton("复查报告归档（拍照保存）", onClick = onOpenReports)
            SpacerH(4)
            BigOutlineButton("加密备份 / 换机恢复", onClick = onOpenBackup)
        }

        SectionCard(title = "服务器地址") {
            Text("应用不预置服务器地址，请向管理员获取后台服务地址后自行填写（以 http:// 或 https:// 开头，含路径前缀如 /healthcare，末尾不要加 /）。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            if (serverUrl.isNotBlank()) {
                Text("当前已保存：$serverUrl", style = MaterialTheme.typography.bodyMedium, color = AppGreenDark)
            } else {
                Text("当前尚未设置服务器地址", style = MaterialTheme.typography.bodyMedium, color = AppRed)
            }
            OutlinedTextField(
                serverInput, { serverInput = it },
                label = { Text("请填写服务器地址（留空以清除已保存地址）", fontSize = 18.sp) },
                textStyle = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            if (share.enabled) {
                Text("当前已开启家属查看，如需修改服务器地址请先关闭家属查看。", style = MaterialTheme.typography.bodyMedium, color = AppAmber)
            }
            vmMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodyLarge, color = if (msg.contains("失败") || msg.contains("请先") || msg.contains("需以")) AppRed else AppGreenDark, modifier = Modifier.clickable { vm.consumeMessage() })
            }
            BigButton("保存服务器地址", enabled = !share.enabled, onClick = { vm.setServerUrl(serverInput) })
        }

        SectionCard(title = "家属查看") {
            if (share.enabled) {
                Text("已开启 · 可查看已绑定的家属设备", style = MaterialTheme.typography.bodyLarge, color = AppGreenDark)
                if (syncText.isNotBlank()) Text(syncText, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            } else {
                Text("未开启。开启后，家属用手机扫码即可查看您的服药、复查和余药情况。", style = MaterialTheme.typography.bodyLarge)
            }
            BigButton(if (share.enabled) "管理家属查看（二维码 / 解绑）" else "开启家属查看", onClick = onOpenSharing)
        }

        SectionCard(title = "当前成员档案（${profile?.avatar ?: ""} ${profile?.name ?: ""}）") {
            if (profile != null) {
                Text("头像（点一下立即更换当前成员头像）", style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.healthcare.elder.data.AVATAR_OPTIONS.forEach { opt ->
                        val chosen = profile.avatar == opt.emoji
                        Box(
                            Modifier.size(56.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (chosen) AppGreen else AVATAR_COLORS[((profile.avatarColor % AVATAR_COLORS.size) + AVATAR_COLORS.size) % AVATAR_COLORS.size])
                                .clickable { vm.updateMemberAvatar(opt.emoji, profile.avatarColor) },
                            contentAlignment = Alignment.Center,
                        ) { Text(opt.emoji, fontSize = 28.sp) }
                    }
                }
                Text("头像底色", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AVATAR_COLORS.forEachIndexed { idx, c ->
                        val chosen = profile.avatarColor == idx
                        Box(
                            Modifier.size(38.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c)
                                .then(if (chosen) Modifier.border(3.dp, AppGreen, androidx.compose.foundation.shape.CircleShape) else Modifier)
                                .clickable { vm.updateMemberAvatar(profile.avatar, idx) }
                        )
                    }
                }
            }
            OutlinedTextField(nickname, { nickname = it }, label = { Text("称呼（如 爸爸、妈妈）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(birthYear, { birthYear = it.filter { c -> c.isDigit() }.take(4) }, label = { Text("出生年份（选填，如 1952）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text("性别", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "不填", "男" to "男", "女" to "女").forEach { (v, label) ->
                    FilterChip(selected = sex == v, onClick = { sex = v }, label = { Text(label, fontSize = 17.sp) })
                }
            }
            OutlinedTextField(allergies, { allergies = it }, label = { Text("过敏或忌口的食物（选填）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
            Text("慢病病种请在“饮食”页选择，多选后会给出对应的饮食建议。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            if (savedMsg.isNotBlank()) Text(savedMsg, color = AppGreenDark, style = MaterialTheme.typography.bodyLarge)
            BigButton("保存档案", onClick = {
                vm.saveProfile(nickname.trim(), birthYear.toIntOrNull(), sex, allergies.trim(), profile?.conditionsCsv.orEmpty().split(',').filter { it.isNotBlank() }.toSet())
                savedMsg = "已保存"
            })
        }

        SectionCard(title = "字号大小") {
            Text("看不清就把字调大，整个应用都会跟着变大。", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1.0f to "标准", 1.2f to "大", 1.4f to "特大").forEach { (scale, label) ->
                    FilterChip(
                        selected = kotlin.math.abs(fontScale - scale) < 0.01f,
                        onClick = { vm.setFontScale(scale) },
                        label = { Text(label, fontSize = 18.sp) },
                    )
                }
            }
        }

        SectionCard(title = "提醒设置") {
            val grace = remember { mutableStateOf(2) }
            LaunchedEffect(Unit) { grace.value = context.getSharedPreferences("elder_prefs", Context.MODE_PRIVATE).getInt("grace_hours", 2) }
            Text("超过计划时间多久算“可能漏服”", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 4).forEach { h ->
                    FilterChip(selected = grace.value == h, onClick = { grace.value = h; vm.setGraceHours(h) }, label = { Text("${h} 小时", fontSize = 17.sp) })
                }
            }
            BigOutlineButton("允许通知（收不到提醒时点这里）", onClick = {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                context.startActivity(intent)
            })
            val am = context.getSystemService(AlarmManager::class.java)
            val exactOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (!exactOk) {
                Text("当前未允许“精确闹钟”，提醒时间可能延迟。", color = AppRed, style = MaterialTheme.typography.bodyMedium)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BigOutlineButton("允许精确闹钟", onClick = {
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                    })
                }
            } else {
                Text("精确闹钟已允许，提醒会更准时。", style = MaterialTheme.typography.bodyMedium, color = AppGreenDark)
            }
            BigOutlineButton("应用电池与自启动设置（保证后台提醒）", onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            })
            Text("提示：在设置里把本应用设为“允许自启动 / 不限制电池”，关机或重启后提醒会自动恢复。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }

        SectionCard(title = "内容与声明") {
            Text("内容来源：国家卫生健康委食养指南、《中国居民膳食指南（2022）》、《中国食物成分表（标准版第6版）》、国家药监局核准的药品说明书等。", style = MaterialTheme.typography.bodyMedium)
            Text(ui.content.meta.disclaimer, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            Text("内容版本：${ui.content.meta.version}（${ui.content.meta.updatedAt}）", style = MaterialTheme.typography.bodySmall, color = Color(0xFF777777))
            Text("应用版本：${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF777777))
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SharingScreen(vm: ElderViewModel, onBack: () -> Unit) {
    val share by vm.share.collectAsStateWithLifecycle()
    val syncText by vm.syncText.collectAsStateWithLifecycle()
    var confirmDisable by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var revokeTarget by remember { mutableStateOf<com.healthcare.core.network.BindingDto?>(null) }

    androidx.compose.runtime.LaunchedEffect(share.enabled) {
        if (!share.enabled) return@LaunchedEffect
        while (true) {
            vm.refreshBindings()
            kotlinx.coroutines.delay(15_000)
        }
    }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BackHeader("家属查看", onBack)
        if (!share.enabled) {
            SectionCard(title = "让家人放心，也让您省心") {
                Text("开启后，已绑定的家属可以在他们的手机上看到：", style = MaterialTheme.typography.bodyLarge)
                Text("• 今天的药吃了没有、有没有漏服\n• 最近 7 天和 30 天的按时服药情况\n• 即将到来的复查和余药不足提醒\n• 您允许共享的药单和基本档案", style = MaterialTheme.typography.bodyLarge)
                Text("数据会加密传输到云端。您可以随时查看已绑定的家属、关闭共享或清空云端数据。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
                share.error?.let { Text(it, color = AppRed, style = MaterialTheme.typography.bodyLarge) }
                share.notice?.let { Text(it, color = AppGreenDark, style = MaterialTheme.typography.bodyLarge) }
                BigButton(if (share.busy) "正在开启…" else "开启家属查看", enabled = !share.busy, onClick = { vm.enableSharing() })
            }
        } else {
            SectionCard(title = "邀请家属扫码绑定") {
                Text("请让家属打开“健康关爱·家属端”，扫描下面的二维码：", style = MaterialTheme.typography.bodyLarge)
                val code = share.bindCode
                if (code != null) {
                    val bitmap = remember(code.qrPayload) { makeQr(code.qrPayload) }
                    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (bitmap != null) {
                            Image(bitmap.asImageBitmap(), contentDescription = "绑定二维码", modifier = Modifier.size(260.dp))
                        }
                        Text(code.code.chunked(4).joinToString(" "), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text("绑定码 ${code.ttlSeconds / 60} 分钟内有效，仅可绑定一位家属。每位家属需要重新生成一次二维码。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666), textAlign = TextAlign.Center)
                        Text("请勿截图发给不信任的人。", style = MaterialTheme.typography.bodySmall, color = AppRed, textAlign = TextAlign.Center)
                    }
                } else {
                    Text("二维码包含一次性绑定码，10 分钟内有效。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF666666))
                }
                BigButton(if (share.busy) "正在生成…" else if (code == null) "生成绑定二维码" else "重新生成二维码", enabled = !share.busy, onClick = { vm.generateBindCode() })
                Text("如果长辈端开启了“绑定需我确认”，家属扫码后还需要您在上方点“允许”。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            }

            val pending = share.bindings.filter { it.status == "pending" }
            if (pending.isNotEmpty()) {
                SectionCard(title = "等待您确认的绑定", background = AppAmberLight) {
                    pending.forEach { b ->
                        Text("${b.counterpartName} 请求绑定", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BigButton("允许", onClick = { vm.confirmBinding(b.id, true) }, enabled = !share.busy, modifier = Modifier.weight(1f))
                            BigOutlineButton("拒绝", onClick = { vm.confirmBinding(b.id, false) }, enabled = !share.busy, modifier = Modifier.weight(1f), color = AppRed)
                        }
                    }
                }
            }

            SectionCard(title = "共享哪些内容") {
                val s = share.settings
                ShareSwitch("服药情况（药单、打卡、漏服、依从率）", s.shareMeds) { vm.updateShareSettings(s.copy(shareMeds = it)) }
                ShareSwitch("复查安排", s.shareFollowups) { vm.updateShareSettings(s.copy(shareFollowups = it)) }
                ShareSwitch("余药不足提醒", s.shareStock) { vm.updateShareSettings(s.copy(shareStock = it)) }
                ShareSwitch("基本档案（昵称、病种，默认关）", s.shareProfile) { vm.updateShareSettings(s.copy(shareProfile = it)) }
                ShareSwitch("绑定前需要我在手机上确认", s.requireConfirm) { vm.updateShareSettings(s.copy(requireConfirm = it)) }
                Text("关闭某项后，家属将无法再看到对应内容，其手机上已下载的对应数据也会被清除。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            }

            SectionCard(title = "已绑定的家属（${share.bindings.size}）") {
                if (share.bindings.isEmpty()) {
                    Text("还没有家属绑定。", style = MaterialTheme.typography.bodyLarge)
                }
                share.bindings.forEach { b ->
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(b.counterpartName.ifBlank { "家属设备" }, style = MaterialTheme.typography.titleMedium)
                                Text(if (b.status == "pending") "等待确认" else "最近活跃：${b.counterpartLastSeenAt.take(16).replace('T', ' ')}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                            }
                            SmallAction("解除绑定", onClick = { revokeTarget = b }, color = AppRed, enabled = !share.busy)
                        }
                        DividerLine()
                    }
                }
            }

            SectionCard(title = "同步与数据") {
                if (syncText.isNotBlank()) Text(syncText, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
                BigOutlineButton("立即同步", onClick = { vm.syncNow() }, enabled = !share.busy)
                BigOutlineButton("清空云端数据并解绑所有家属", onClick = { confirmWipe = true }, enabled = !share.busy, color = AppRed)
                BigOutlineButton("关闭家属查看", onClick = { confirmDisable = true }, enabled = !share.busy, color = AppRed)
            }
        }
        share.error?.let { if (share.enabled) Text(it, color = AppRed, style = MaterialTheme.typography.bodyLarge) }
        share.notice?.let { if (share.enabled) Text(it, color = AppGreenDark, style = MaterialTheme.typography.bodyLarge) }
        Spacer(Modifier.height(24.dp))
    }

    revokeTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("解除与「${b.counterpartName}」的绑定？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("解除后对方将立即无法查看您的健康数据。", style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { vm.revokeBinding(b.id); revokeTarget = null }) { Text("解除绑定", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { revokeTarget = null }) { Text("取消", fontSize = 20.sp) } },
        )
    }
    if (confirmDisable) {
        AlertDialog(
            onDismissRequest = { confirmDisable = false },
            title = { Text("关闭家属查看？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("关闭后所有家属会被解绑，云端数据会被删除，家属端将无法再查看。", style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { confirmDisable = false; vm.disableSharing() }) { Text("确认关闭", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("取消", fontSize = 20.sp) } },
        )
    }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("清空云端数据？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("云端已同步的数据将被删除，所有家属会被解绑。本机上的记录不受影响。", style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { confirmWipe = false; vm.deleteCloudData() }) { Text("清空并解绑", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("取消", fontSize = 20.sp) } },
        )
    }
}

@Composable
private fun ShareSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun makeQr(payload: String): android.graphics.Bitmap? = runCatching {
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 600, 600, hints)
    val bmp = android.graphics.Bitmap.createBitmap(600, 600, android.graphics.Bitmap.Config.ARGB_8888)
    for (x in 0 until 600) for (y in 0 until 600) {
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    bmp
}.getOrNull()
