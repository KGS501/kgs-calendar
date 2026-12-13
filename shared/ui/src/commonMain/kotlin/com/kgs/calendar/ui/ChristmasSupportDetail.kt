package com.kgs.calendar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.ui.platform.LocalPlatformContext
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource

/** Decorative snowflakes behind the text, without adding height or a separate touch target. */
@Composable
internal fun WinterDecoration(modifier: Modifier) {
    Canvas(modifier) {
        val radius = minOf(size.height * 0.32f, 20.dp.toPx())
        val center = Offset(size.width - 22.dp.toPx(), size.height * 0.45f)
        val snow = Color.White.copy(alpha = 0.15f)
        repeat(6) { arm ->
            rotate(arm * 60f, center) {
                val tip = center + Offset(0f, radius)
                val branch = center + Offset(0f, radius * 0.54f)
                drawLine(snow, center, tip, 1.4.dp.toPx())
                for (side in listOf(-1, 1)) {
                    drawLine(snow, branch, branch + Offset(side * radius * 0.25f, radius * 0.2f), 1.4.dp.toPx())
                }
            }
        }
        drawCircle(Color(0xFFFFD995), 2.dp.toPx(), center - Offset(radius * 1.5f, -radius * 0.52f))
        drawCircle(Color(0xFFFFE6B9), 1.5.dp.toPx(), center - Offset(radius * 1.9f, radius * 0.24f))
    }
}

@Composable
internal fun ChristmasSupportDetail(
    task: TaskEntity,
    sponsorLinks: SponsorLinks,
    onDone: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalPlatformContext.current
    val hasOpened by sponsorLinks.opened.collectAsState(initial = false)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).sheetContentPart("christmas").padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().then(LocalSheetHeaderDragModifier.current)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF123F35), Color(task.color), Color(0xFF397867)))),
        ) {
            ChristmasPresents(Modifier.matchParentSize())
            Column(
                Modifier.fillMaxWidth().heightIn(min = 132.dp).padding(start = 18.dp, end = 112.dp, top = 18.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(task.localizedTaskTimeLabel(), color = Color(0xFFFFE6B9), style = MaterialTheme.typography.labelLarge)
                Text(
                    task.title, color = Color.White, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, lineHeight = 25.sp,
                )
            }
        }
        Text(
            task.notes.orEmpty(), Modifier.padding(top = 18.dp, start = 6.dp, end = 6.dp),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
        )
        TextButton(onClick = { sponsorLinks.open(context, onlyIfNew = false) }) {
            Text(stringResource(Res.string.support_this_app))
            Spacer(Modifier.width(6.dp))
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onRemove) { Text(stringResource(Res.string.remove)) }
            Button(
                onClick = {
                    onDone()
                    sponsorLinks.open(context, onlyIfNew = true)
                },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF962D40), contentColor = Color.White),
            ) {
                GiftIcon(Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(Res.string.merry_christmas), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                    if (!hasOpened) {
                        Text(
                            stringResource(Res.string.opens_github_sponsors), color = Color(0xFFFFE6B9),
                            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
