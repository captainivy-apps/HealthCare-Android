package com.healthcare.elder.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.healthcare.elder.data.AVATAR_OPTIONS
import com.healthcare.elder.data.ProfileEntity
import com.healthcare.elder.data.ReportEntity
import com.healthcare.elder.util.OcrParser
import com.healthcare.elder.util.VoiceParse
import java.io.File
import java.time.LocalDate

/** Button that launches the system speech recognizer and returns recognised Chinese text. */
@Composable
fun VoiceInputButton(label: String, onText: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val currentOnText by rememberUpdatedState(onText)
    var error by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (res.resultCode != Activity.RESULT_OK || text.isNullOrBlank()) {
            error = "没有听清，请再试一次，或直接手动输入"
        } else {
            error = ""
            currentOnText(text)
        }
    }
    Column(modifier) {
        BigOutlineButton(label, onClick = {
            try {
                launcher.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, label)
                    }
                )
            } catch (e: Exception) {
                error = "本机没有可用的语音识别服务，请手动输入"
            }
        })
        if (error.isNotBlank()) Text(error, color = AppRed, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun MembersScreen(vm: ElderViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var relation by rememberSaveable { mutableStateOf("") }
    var avatarIdx by rememberSaveable { mutableStateOf(0) }
    var colorIdx by rememberSaveable { mutableStateOf(0) }
    var birthYear by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ProfileEntity?>(null) }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BackHeader("家庭成员", onBack)
        Text("每位成员有独立的头像、药单、服药记录、复查和报告，点一下头像即可切换。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
        msg?.let { Text(it, color = AppGreenDark, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clickable { vm.consumeMessage() }) }

        ui.profiles.forEach { p ->
            val active = p.id == ui.activeUserId
            SectionCard(background = if (active) AppGreenLight else Color.White) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MemberAvatar(p, 60, selected = active)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, style = MaterialTheme.typography.titleLarge)
                            if (active) {
                                Spacer(Modifier.size(8.dp))
                                StatusPill("当前", Color.White, AppGreenDark)
                            }
                        }
                        val info = buildList {
                            if (p.relation.isNotBlank()) add(p.relation)
                            if (p.sex.isNotBlank()) add(p.sex)
                            p.birthYear?.let { add("${it} 年生") }
                        }.joinToString(" · ")
                        if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
                        val conditions = p.conditionsCsv.split(',').filter { it.isNotBlank() }
                            .map { code -> ui.content.conditions.firstOrNull { it.code == code }?.name ?: code }
                        Text(if (conditions.isEmpty()) "尚未选择慢病" else "慢病：${conditions.joinToString("、")}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!active) SmallAction("切换到 ${p.name}", onClick = { vm.switchUser(p.id) })
                    SmallAction("删除", onClick = { deleteTarget = p }, color = AppRed)
                }
            }
        }

        if (showAdd) {
            SectionCard(title = "添加家庭成员") {
                OutlinedTextField(name, { name = it }, label = { Text("称呼（如 爸爸、妈妈）*", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
                VoiceInputButton("🎤 说出称呼", onText = { name = it.take(8) })
                OutlinedTextField(
                    birthYear, { birthYear = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("出生年份（选填，如 1958）", fontSize = 18.sp) },
                    textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                Text("关系", style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("爸爸", "妈妈", "爷爷", "奶奶", "本人", "其他").forEach { r ->
                        FilterChip(selected = relation == r, onClick = { relation = r }, label = { Text(r, fontSize = 17.sp) })
                    }
                }
                Text("选择头像（点一下选中）", style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AVATAR_OPTIONS.forEachIndexed { idx, opt ->
                        Box(
                            Modifier.size(58.dp).clip(CircleShape).background(AVATAR_PREVIEW_COLORS[colorIdx % AVATAR_PREVIEW_COLORS.size])
                                .then(if (avatarIdx == idx) Modifier.border(3.dp, AppGreen, CircleShape) else Modifier)
                                .clickable { avatarIdx = idx },
                            contentAlignment = Alignment.Center,
                        ) { Text(opt.emoji, fontSize = 30.sp) }
                    }
                }
                Text("头像底色", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AVATAR_PREVIEW_COLORS.forEachIndexed { idx, c ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(c)
                                .then(if (colorIdx == idx) Modifier.border(3.dp, AppGreen, CircleShape) else Modifier)
                                .clickable { colorIdx = idx }
                        )
                    }
                }
                BigButton("添加并切换到该成员", enabled = name.isNotBlank(), onClick = {
                    val n = name.trim()
                    vm.addMember(n, AVATAR_OPTIONS[avatarIdx].emoji, colorIdx, relation, birthYear.toIntOrNull()) { newId ->
                        vm.switchUser(newId)
                    }
                    name = ""; relation = ""; birthYear = ""; showAdd = false
                })
            }
        } else {
            BigButton("＋ 添加家庭成员", onClick = { showAdd = true })
        }
        Text("删除成员会同时删除该成员的用药、服药记录、复查和归档报告（本机及云端下次同步后生效），且无法撤销。至少保留一位成员。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF777777))
        Spacer(Modifier.height(20.dp))
    }

    deleteTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除成员「${p.name}」？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("该成员的全部用药、记录、复查和报告都会被删除，无法恢复。", style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { vm.deleteMember(p.id); deleteTarget = null }) { Text("确认删除", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消", fontSize = 20.sp) } },
        )
    }
}

private val AVATAR_PREVIEW_COLORS = listOf(
    Color(0xFFDCEFE4), Color(0xFFFCE3D6), Color(0xFFDDE8FA), Color(0xFFF6E7C8),
    Color(0xFFEADDF5), Color(0xFFD9F0F2), Color(0xFFF5DCE4), Color(0xFFE4EADB),
)

@Composable
fun ReportsScreen(vm: ElderViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var examDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var hospital by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingDelete by remember { mutableStateOf<ReportEntity?>(null) }
    var showAdd by rememberSaveable { mutableStateOf(true) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> photoUri = uri }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BackHeader("复查报告归档", onBack)
        Text("当前成员：${ui.activeProfile?.avatar ?: ""} ${ui.activeProfile?.name ?: ""}。把化验单、检查报告拍照保存到手机里，就诊时随时翻看；报告仅存本机，不会上传给家属。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))

        if (showAdd) {
            SectionCard(title = "添加一份报告") {
                OutlinedTextField(title, { title = it }, label = { Text("报告名称（如 糖化血红蛋白）*", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
                VoiceInputButton("🎤 说出报告名称", onText = { title = it.take(30) })
                OutlinedTextField(examDate, { examDate = it }, label = { Text("检查日期（yyyy-MM-dd）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(hospital, { hospital = it }, label = { Text("医院/科室（选填）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(note, { note = it }, label = { Text("关键结果或医生嘱咐（选填）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
                val uri = photoUri
                val bmp = remember(uri) {
                    uri?.let { u -> runCatching { context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }.getOrNull() }
                }
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), contentDescription = "报告照片预览", modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigOutlineButton(if (photoUri == null) "📷 拍照 / 选择报告照片" else "重新选择照片", onClick = { pickImage.launch("image/*") }, modifier = Modifier.weight(1f))
                }
                if (error.isNotBlank()) Text(error, color = AppRed, style = MaterialTheme.typography.bodyLarge)
                BigButton("保存报告", enabled = title.isNotBlank(), onClick = {
                    val validDate = runCatching { LocalDate.parse(examDate.trim()) }.isSuccess
                    if (!validDate) { error = "日期格式应为 yyyy-MM-dd" } else {
                        vm.addReport(title.trim(), examDate.trim(), hospital.trim(), note.trim(), photoUri) {
                            title = ""; note = ""; hospital = ""; photoUri = null; error = ""; showAdd = false
                        }
                    }
                })
            }
        } else {
            BigButton("＋ 添加报告", onClick = { showAdd = true })
        }

        Text("已归档报告（${ui.reports.size} 份）", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        if (ui.reports.isEmpty()) Text("还没有归档报告。", style = MaterialTheme.typography.bodyLarge)
        ui.reports.forEach { r ->
            SectionCard {
                Text(r.title, style = MaterialTheme.typography.titleLarge)
                Text(r.examDate + if (r.hospital.isNotBlank()) " · ${r.hospital}" else "", style = MaterialTheme.typography.bodyLarge)
                if (r.note.isNotBlank()) Text(r.note, style = MaterialTheme.typography.bodyMedium)
                if (r.photoPath.isNotBlank()) {
                    val bmp = remember(r.photoPath) { runCatching { BitmapFactory.decodeFile(r.photoPath) }.getOrNull() }
                    if (bmp != null) {
                        Image(bmp.asImageBitmap(), contentDescription = "报告照片", modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)))
                    } else {
                        Text("（照片文件已丢失）", style = MaterialTheme.typography.bodySmall, color = Color(0xFF888888))
                    }
                }
                SmallAction("删除这份报告", onClick = { pendingDelete = r }, color = AppRed)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    pendingDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除报告「${r.title}」？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("报告文字和照片都会从本机删除，无法恢复。", style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { vm.deleteReport(r); pendingDelete = null }) { Text("删除", color = AppRed, fontSize = 20.sp, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消", fontSize = 20.sp) } },
        )
    }
}

@Composable
fun BackupScreen(vm: ElderViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var passphrase by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            busy = true
            vm.exportBackup(uri, passphrase) { ok, msg -> busy = false; message = msg }
        }
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            vm.importBackup(uri, passphrase) { ok, msg -> busy = false; message = msg }
        }
    }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackHeader("加密备份 / 换机恢复", onBack)
        SectionCard(title = "这是什么？") {
            Text("把本机所有家庭成员的数据（档案、药单、服药记录、复查、归档报告及照片）打包成一个加密文件。换新手机或重装应用后，选择该文件并输入密码即可恢复。", style = MaterialTheme.typography.bodyLarge)
            Text("• 文件用您设置的密码通过 PBKDF2 + AES-256-GCM 加密，忘记密码无法恢复。\n• 备份包含健康隐私，请妥善保管，不要发给不信任的人。\n• 恢复会覆盖本机现有数据。\n• 家属绑定关系不会随备份迁移，换机后请让家属重新扫码绑定。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
        }
        SectionCard(title = "设置备份密码") {
            OutlinedTextField(passphrase, { passphrase = it }, label = { Text("密码（至少 6 位，务必记牢）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(confirm, { confirm = it }, label = { Text("再输入一次密码（导出时核对）", fontSize = 18.sp) }, textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (busy) Text("正在处理，请稍候…", color = AppGreenDark, style = MaterialTheme.typography.bodyLarge)
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyLarge, color = if (message.contains("失败") || message.contains("不正确") || message.contains("无法") || message.contains("损坏")) AppRed else AppGreenDark)
            BigButton("导出加密备份文件", enabled = !busy && passphrase.length >= 6, onClick = {
                if (passphrase != confirm) { message = "两次输入的密码不一致，请重新输入" }
                else { message = ""; createDoc.launch("healthcare-backup-${LocalDate.now()}.hcbak") }
            })
            BigOutlineButton("从备份文件恢复（会覆盖本机数据）", enabled = !busy && passphrase.isNotBlank(), onClick = { message = ""; openDoc.launch(arrayOf("application/octet-stream", "*/*")) })
            if (passphrase.length in 1..5) Text("密码至少 6 位", color = AppRed, style = MaterialTheme.typography.bodySmall)
        }
        SectionCard(title = "小提示") {
            Text("• 建议先把备份文件保存到电脑或 U 盘，再在新手机中选择“从备份文件恢复”。\n• 备份文件扩展名为 .hcbak，恢复时如果系统看不到文件，请在文件选择器中允许显示所有文件类型。\n• 恢复完成后，请检查“今天”页面的用药提醒时间是否正常，并为新手机重新允许通知和精确闹钟权限。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun PillOcrScreen(vm: ElderViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> hasCamera = granted }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val imageCapture = remember { mutableStateOf<ImageCapture?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val recognizer = remember { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }

    DisposableEffect(hasCamera, lifecycleOwner) {
        var provider: ProcessCameraProvider? = null
        if (hasCamera) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    provider = future.get()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                    imageCapture.value = capture
                    provider?.unbindAll()
                    provider?.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                } catch (e: Exception) {
                    error = "相机无法启动，请检查相机权限或改用手动输入"
                }
            }, executor)
        }
        onDispose {
            try { provider?.unbindAll() } catch (_: Exception) {}
            imageCapture.value = null
        }
    }
    DisposableEffect(Unit) { onDispose { runCatching { recognizer.close() } } }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackHeader("拍照识别药盒", onBack)
        Text("把药盒正面（有药名和规格的一面）放平、对准框内，光线充足、字迹清晰，然后点“拍照识别”。识别结果会填回添加用药页面，请务必核对。", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
        if (!hasCamera) {
            SectionCard {
                Text("需要相机权限才能拍照识别药盒（照片只在本机识别，不会上传）。", style = MaterialTheme.typography.bodyLarge)
                BigButton("允许使用相机", onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) })
            }
        } else {
            Box(Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            }
        }
        if (busy) Text("正在识别药盒文字，请稍候…", style = MaterialTheme.typography.bodyLarge, color = AppGreenDark)
        if (error.isNotBlank()) Text(error, color = AppRed, style = MaterialTheme.typography.bodyLarge)
        BigButton(if (busy) "识别中…" else "📷 拍照识别", enabled = hasCamera && !busy && imageCapture.value != null, onClick = {
            val capture = imageCapture.value ?: return@BigButton
            busy = true
            error = ""
            capture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val media = image.image
                    if (media == null) { image.close(); busy = false; return }
                    val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
                    recognizer.process(input)
                        .addOnSuccessListener { result ->
                            if (result.text.isBlank()) error = "没有识别到文字，请让药盒更清晰、占满画面后重试"
                            else {
                                vm.setOcrResult(OcrParser.parse(result.text))
                                busy = false
                                onBack()
                            }
                        }
                        .addOnFailureListener { error = "识别失败：${it.message ?: "请重试"}" }
                        .addOnCompleteListener {
                            image.close()
                            busy = false
                        }
                }
                override fun onError(exception: ImageCaptureException) {
                    busy = false
                    error = "拍照失败：${exception.message ?: "请重试"}"
                }
            })
        })
        BigOutlineButton("不拍照了，返回手动填写", onClick = onBack, enabled = !busy)
        Text("识别用的是手机端离线文字识别，不会上传药盒照片。药名相似、规格复杂时容易识别错，请以药盒和说明书为准。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF777777))
        Spacer(Modifier.height(20.dp))
    }
}

/** Fills medication form fields from OCR/voice results; used by AddMedicationScreen. */
fun applyVoiceToForm(parsed: com.healthcare.elder.util.ParsedMedication): String = parsed.name + " " + parsed.times.joinToString(" ")
