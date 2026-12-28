package com.kgs.calendar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.TabletMac
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.ui.platform.PlatformFeatures
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource

@Composable
internal fun WhatsNewDialog(onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss, properties = WideDialogProperties) {
        Surface(
            modifier = Modifier.wideDialogWidth().padding(vertical = 16.dp).dialogEntrance(),
            shape = DialogShape,
            color = popupSurfaceColor(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Column(
                    Modifier.weight(1f, fill = false).fadingScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().background(colors.primaryContainer, RoundedCornerShape(20.dp)).padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            ReleaseName(colors.onPrimaryContainer)
                            Text(stringResource(Res.string.whats_new), Modifier.semantics { heading() },
                                color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold,
                                fontSize = 26.sp, lineHeight = 31.sp)
                        }
                        // A miniature week with a highlighted day and overlapping appointments.
                        Canvas(Modifier.size(76.dp, 64.dp)) {
                            val x = size.width / 76f
                            val y = size.height / 64f
                            fun block(left: Int, top: Int, width: Int, height: Int, color: Color) {
                                drawRoundRect(color, Offset(left * x, top * y), Size(width * x, height * y),
                                    CornerRadius(5 * x, 5 * y))
                            }
                            block(4, 4, 68, 56, colors.surface)
                            for (i in 0..4) {
                                drawCircle(if (i == 2) colors.primary else colors.onSurface.copy(alpha = .28f),
                                    x * (if (i == 2) 4f else 2f), Offset((14 + i * 12) * x, 14 * y))
                            }
                            block(10, 23, 30, 8, colors.primary)
                            block(34, 34, 32, 8, colors.tertiary)
                            block(22, 45, 28, 8, colors.secondary)
                        }
                    }
                    // The news of this release; see SettingsStore.WHATS_NEW_RELEASE for when to add to them.
                    if (PlatformFeatures.isWindows) {
                        Highlight(Icons.Default.PictureInPictureAlt, colors.primaryContainer, colors.onPrimaryContainer,
                            stringResource(Res.string.news_windows), stringResource(Res.string.news_windows_body))
                        Highlight(Icons.Default.Keyboard, colors.tertiaryContainer, colors.onTertiaryContainer,
                            stringResource(Res.string.news_shortcuts), stringResource(Res.string.news_shortcuts_body))
                    } else {
                        Highlight(Icons.Default.TabletMac, colors.primaryContainer, colors.onPrimaryContainer,
                            stringResource(Res.string.news_tablet), stringResource(Res.string.news_tablet_body))
                    }
                    Highlight(Icons.Default.ViewDay, colors.tertiaryContainer, colors.onTertiaryContainer,
                        stringResource(Res.string.news_day), stringResource(Res.string.news_day_body))
                    Highlight(Icons.Default.RestoreFromTrash, colors.secondaryContainer, colors.onSecondaryContainer,
                        stringResource(Res.string.news_series), stringResource(Res.string.news_series_body))
                    Highlight(Icons.Outlined.CenterFocusStrong, colors.primaryContainer, colors.onPrimaryContainer,
                        stringResource(Res.string.news_selection), stringResource(Res.string.news_selection_body))
                    Highlight(Icons.Default.Layers, colors.tertiaryContainer, colors.onTertiaryContainer,
                        stringResource(Res.string.news_overlap), stringResource(Res.string.news_overlap_body))
                    // Windows already drew the pulse less often.
                    if (!PlatformFeatures.isWindows) {
                        Highlight(Icons.Default.BatteryChargingFull, colors.secondaryContainer, colors.onSecondaryContainer,
                            stringResource(Res.string.news_battery), stringResource(Res.string.news_battery_body))
                    }
                }
                Spacer(Modifier.height(20.dp))
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.news_done))
                }
            }
        }
    }
}

/** The app and its release. With large text the release goes on a line of its own; as one text it broke after "V.". */
@Composable
internal fun ReleaseName(color: Color) {
    FlowRow(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (part in listOf("KGS Calendar", SettingsStore.WHATS_NEW_RELEASE)) {
            Text(part, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun Highlight(icon: ImageVector, background: Color, tint: Color, title: String, description: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = tint)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 19.sp)
        }
    }
}
