package com.healthcare.elder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val AppGreen = Color(0xFF0B6E4F)
val AppGreenDark = Color(0xFF07543C)
val AppGreenLight = Color(0xFFE3F3EC)
val AppRed = Color(0xFFB3261E)
val AppRedLight = Color(0xFFFCE8E6)
val AppAmber = Color(0xFF8A5A00)
val AppAmberLight = Color(0xFFFFF4D6)
val AppBlue = Color(0xFF1B5E9E)
val AppBlueLight = Color(0xFFE6F0FA)
val AppBg = Color(0xFFF7F7F2)

private val HealthColors = lightColorScheme(
    primary = AppGreen,
    onPrimary = Color.White,
    primaryContainer = AppGreenLight,
    onPrimaryContainer = AppGreenDark,
    secondary = AppBlue,
    background = AppBg,
    surface = Color.White,
    onSurface = Color(0xFF1B1B1B),
    error = AppRed,
)

private val HealthTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 20.sp, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontSize = 18.sp, lineHeight = 27.sp),
    bodySmall = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
)

@Composable
fun HealthTheme(fontScale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, (density.fontScale * fontScale).coerceAtMost(2f * density.fontScale))
    ) {
        MaterialTheme(colorScheme = HealthColors, typography = HealthTypography, content = content)
    }
}

/** Full-width primary action, at least 64dp tall and readable at 200% font scale. */
@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = AppGreen,
    contentColor: Color = Color.White,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(64.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contentColor, disabledContainerColor = Color(0xFFD6D6D6)),
    ) {
        Text(text, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
fun BigOutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = AppGreen) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(60.dp),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(2.dp, color),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
    ) {
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    background: Color = Color.White,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = background),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!title.isNullOrBlank()) {
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
fun Row2(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        left()
        Spacer(Modifier.width(12.dp))
        right()
    }
}

@Composable
fun LabelValue(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun SmallAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = AppGreen, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.height(52.dp)) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) color else Color.Gray)
    }
}

@Composable
fun StatusPill(text: String, background: Color, foreground: Color) {
    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = background)) {
        Text(
            text,
            color = foreground,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun SpeakButton(text: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tts = androidx.compose.runtime.remember {
        android.speech.tts.TextToSpeech(context) { }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { tts.stop(); tts.shutdown() }
    }
    BigOutlineButton(text = "朗读这段内容", onClick = {
        tts.language = java.util.Locale.SIMPLIFIED_CHINESE
        tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "hc_${System.currentTimeMillis()}")
    })
}

@Composable
fun DividerLine() {
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Color(0xFFE4E4E0))
}

@Composable
fun SpacerH(height: Int = 8) = Spacer(Modifier.height(height.dp))

@Composable
fun IconBadge(text: String, color: Color) {
    Text(text, fontSize = 34.sp, color = color, modifier = Modifier.size(44.dp), textAlign = TextAlign.Center)
}

val AVATAR_COLORS = listOf(
    Color(0xFFDCEFE4), Color(0xFFFCE3D6), Color(0xFFDDE8FA), Color(0xFFF6E7C8),
    Color(0xFFEADDF5), Color(0xFFD9F0F2), Color(0xFFF5DCE4), Color(0xFFE4EADB),
)

@Composable
fun MemberAvatar(profile: com.healthcare.elder.data.ProfileEntity, size: Int, selected: Boolean = false, dim: Boolean = false) {
    val bg = AVATAR_COLORS[((profile.avatarColor % AVATAR_COLORS.size) + AVATAR_COLORS.size) % AVATAR_COLORS.size]
    val base = Modifier.size(size.dp).clip(androidx.compose.foundation.shape.CircleShape).background(bg)
    val ring = if (selected) Modifier.then(Modifier.padding(0.dp)) else Modifier
    Box(
        modifier = (if (selected) Modifier.padding(0.dp).then(Modifier.size(size.dp)).clip(androidx.compose.foundation.shape.CircleShape).background(AppGreen) else base).padding(if (selected) 3.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(if (selected) (size - 6).dp else size.dp).clip(androidx.compose.foundation.shape.CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Text(profile.avatar, fontSize = (size * 0.55f).sp)
        }
    }
}
