package ir.tino.assistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.tino.assistant.system.PermissionUtils
import ir.tino.assistant.system.TinoPermission
import ir.tino.assistant.util.PersianText
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    ui: TinoUiState,
    onDismiss: () -> Unit,
    onSpeakRepliesChange: (Boolean) -> Unit,
    onConversationModeChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onThemeModeChange: (String) -> Unit,
    onTtsLanguageChange: (String) -> Unit,
    onRetryPersianTts: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onOpenPermissions: () -> Unit,
    onClearHistory: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val missingCount = PermissionUtils.missing(LocalContext.current).size
    var localRate by remember(ui.settings.speechRate) { mutableFloatStateOf(ui.settings.speechRate) }
    val rateLabel = PersianText.toPersianDigits(String.format(Locale.US, "%.1f", localRate)) + " برابر"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("تنظیمات تینو", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                    Text(
                        "صدا، ظاهر و دسترسی‌ها",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            SectionLabel("صدا و گفتگو")

            SettingsSwitchRow(
                icon = Icons.Rounded.VolumeUp,
                title = "پاسخ صوتی",
                subtitle = "پاسخ‌های تینو با صدا خوانده شوند.",
                checked = ui.settings.speakReplies,
                onCheckedChange = onSpeakRepliesChange
            )
            Spacer(Modifier.height(8.dp))
            SettingsSwitchRow(
                icon = Icons.Rounded.GraphicEq,
                title = "ادامه گفتگو",
                subtitle = "پس از هر پاسخ، بدون گفتن «تینو» دوباره گوش بده.",
                checked = ui.settings.conversationMode,
                onCheckedChange = onConversationModeChange
            )

            if (!ui.engine.persianTtsAvailable) {
                Spacer(Modifier.height(10.dp))
                NoticeCard(
                    icon = Icons.Rounded.Warning,
                    text = "صدای فارسی روی این گوشی نصب نیست؛ پاسخ‌ها به انگلیسی خوانده می‌شوند. برای شنیدن فارسی، داده صدای فارسی را از اینترنت دریافت کنید یا از تنظیمات اندروید نصب کنید.",
                    tint = colors.tertiary
                )
                Spacer(Modifier.height(8.dp))
                SettingsActionRow(
                    icon = Icons.Rounded.CloudDownload,
                    title = "دریافت صدای فارسی از اینترنت",
                    subtitle = "موتور صدای سیستم، داده زبان فارسی را دانلود می‌کند.",
                    onClick = onRetryPersianTts
                )
                Spacer(Modifier.height(8.dp))
                SettingsActionRow(
                    icon = Icons.Rounded.Settings,
                    title = "نصب داده صدای فارسی",
                    subtitle = "باز کردن نصب داده‌های تبدیل متن به گفتار اندروید",
                    onClick = onOpenTtsSettings
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "سرعت صحبت",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = rateLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Slider(
                value = localRate,
                onValueChange = { localRate = it },
                onValueChangeFinished = { onSpeechRateChange(localRate) },
                valueRange = 0.7f..1.4f,
                steps = 6
            )

            Spacer(Modifier.height(14.dp))
            SectionLabel("زبان پاسخ دستیار")
            TtsLanguageSelector(selected = ui.settings.ttsLanguage, onSelect = onTtsLanguageChange)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "خودکار: اگر صدای فارسی روی گوشی در دسترس نباشد، پاسخ‌ها انگلیسی می‌شوند. فرمان‌ها همچنان فارسی هستند.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            SectionLabel("ظاهر برنامه")
            ThemeModeSelector(selected = ui.settings.themeMode, onSelect = onThemeModeChange)

            Spacer(Modifier.height(18.dp))
            SectionLabel("دسترسی‌ها و داده‌ها")
            SettingsActionRow(
                icon = Icons.Rounded.Security,
                title = "مدیریت دسترسی‌ها",
                subtitle = if (missingCount == 0) {
                    "همه دسترسی‌ها فعال است."
                } else {
                    "${PersianText.toPersianDigits(missingCount.toString())} دسترسی هنوز داده نشده است."
                },
                onClick = onOpenPermissions
            )
            Spacer(Modifier.height(8.dp))
            SettingsActionRow(
                icon = Icons.Rounded.DeleteOutline,
                title = "پاک کردن تاریخچه گفتگو",
                subtitle = "همه پیام‌های گفتگو حذف می‌شوند.",
                tint = colors.error,
                onClick = onClearHistory
            )

            Spacer(Modifier.height(20.dp))
            Text(
                text = "تینو • نسخه ۱٫۰٫۰",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceVariant.copy(alpha = 0.38f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(6.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.onPrimary,
                    checkedTrackColor = colors.primary,
                    uncheckedThumbColor = colors.onSurfaceVariant,
                    uncheckedTrackColor = colors.surfaceVariant,
                    uncheckedBorderColor = colors.outline
                )
            )
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tint: Color? = null
) {
    val colors = MaterialTheme.colorScheme
    val iconTint = tint ?: colors.primary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceVariant.copy(alpha = 0.38f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconTint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ThemeModeSelector(
    selected: String,
    onSelect: (String) -> Unit
) {
    OptionSelector(
        selected = selected,
        options = listOf("system" to "سیستم", "dark" to "تاریک", "light" to "روشن"),
        onSelect = onSelect
    )
}

@Composable
private fun TtsLanguageSelector(
    selected: String,
    onSelect: (String) -> Unit
) {
    OptionSelector(
        selected = selected,
        options = listOf("auto" to "خودکار", "fa" to "فارسی", "en" to "English"),
        onSelect = onSelect
    )
}

@Composable
private fun OptionSelector(
    selected: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.45f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) colors.primary else Color.Transparent,
                border = if (isSelected) null else BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun NoticeCard(
    icon: ImageVector,
    text: String,
    tint: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tint.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsSheet(
    missing: List<TinoPermission>,
    onDismiss: () -> Unit,
    onGrant: () -> Unit,
    onOpenSystemSettings: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("دسترسی‌های تینو", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                    Text(
                        "برای انجام دستورهای شما",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "تینو اطلاعات شما را فقط روی همین گوشی پردازش می‌کند. هر دسترسی را می‌توانید از تنظیمات اندروید پس بگیرید.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TinoPermission.entries.forEach { permission ->
                    PermissionRow(
                        permission = permission,
                        granted = permission !in missing
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onGrant,
                enabled = missing.isNotEmpty(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = if (missing.isEmpty()) "همه دسترسی‌ها فعال است" else "اعطای دسترسی‌های لازم",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenSystemSettings,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "باز کردن تنظیمات برنامه",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "اگر پنجره اجازه فقط یک بار نمایش داده شد، دسترسی را از «تنظیمات برنامه» فعال کنید.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PermissionRow(
    permission: TinoPermission,
    granted: Boolean
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(
            1.dp,
            if (granted) colors.primary.copy(alpha = 0.22f) else colors.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (granted) colors.primary.copy(alpha = 0.12f)
                        else colors.surfaceVariant.copy(alpha = 0.8f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = permissionIcon(permission),
                    contentDescription = null,
                    tint = if (granted) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = permission.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (granted) "فعال" else "غیرفعال",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (granted) colors.primary else colors.tertiary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = permission.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (granted) colors.primary else colors.tertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun permissionIcon(permission: TinoPermission): ImageVector = when (permission) {
    TinoPermission.RECORD_AUDIO -> Icons.Rounded.Mic
    TinoPermission.READ_CONTACTS -> Icons.Rounded.Person
    TinoPermission.CALL_PHONE -> Icons.Rounded.Phone
    TinoPermission.READ_SMS -> Icons.Rounded.Sms
    TinoPermission.SEND_SMS -> Icons.Rounded.Send
    TinoPermission.READ_MEDIA_AUDIO -> Icons.Rounded.LibraryMusic
    TinoPermission.POST_NOTIFICATIONS -> Icons.Rounded.Lock
}

@Composable
fun OnboardingDialog(
    onDismiss: () -> Unit,
    onGrant: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(colors.primary, colors.secondary))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "به تینو خوش آمدید",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface
                    )
                    Text(
                        text = "دستیار صوتی فارسی",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "تینو با زبان فارسی با شما حرف می‌زند؛ تماس می‌گیرد، پیامک می‌خواند و کد تأیید را پیدا و کپی می‌کند.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OnboardingPoint(
                    icon = Icons.Rounded.Mic,
                    title = "با صدای «تینو» بیدارش کنید",
                    subtitle = "پس از فعال‌سازی، بدون باز کردن برنامه گوش می‌دهد."
                )
                Spacer(Modifier.height(8.dp))
                OnboardingPoint(
                    icon = Icons.Rounded.Phone,
                    title = "تماس، پیامک و کد تأیید",
                    subtitle = "مثلاً بگویید «با محمد رضایی تماس بگیر»."
                )
                Spacer(Modifier.height(8.dp))
                OnboardingPoint(
                    icon = Icons.Rounded.Lock,
                    title = "دسترسی‌ها با اجازه شما",
                    subtitle = "برای کار کامل، چند دسترسی لازم است."
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onGrant,
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "فعال‌سازی دسترسی‌ها",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "بعداً",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
private fun OnboardingPoint(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(colors.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(17.dp)
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}
