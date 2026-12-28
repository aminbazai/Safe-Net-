package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppRule
import com.example.data.model.BedtimeHelper
import com.example.ui.i18n.SafeNestStrings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max

/**
 * Opens real coordinates in Google Maps (or any installed geo-handler app) without
 * requiring a Google Maps SDK API key.
 */
fun openInGoogleMaps(
    context: Context,
    latitude: Double,
    longitude: Double,
    label: String = "Child Location",
) {
    val encodedLabel = Uri.encode(label.ifBlank { "Child Location" })
    val geoUri = Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude($encodedLabel)")
    val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
    val webUri = Uri.parse("https://maps.google.com/?q=$latitude,$longitude")
    try {
        context.startActivity(mapIntent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
        } catch (_: Exception) {
            Toast.makeText(context, "No maps app or browser available.", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun OpenInMapsButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    testTag: String = "open_in_maps_button",
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .height(48.dp)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = Icons.Outlined.Map,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

data class DailyChartBar(
    val dateKey: String,
    val dayLabel: String,
    val minutes: Long,
)

/**
 * Builds an ordered 7-day window (oldest -> today) filling missing days with 0m.
 */
fun buildLastSevenDaysBars(
    usageByDate: Map<String, Long>,
    todayMinutesFallback: Long = 0L,
): List<DailyChartBar> {
    val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val dayFmt = SimpleDateFormat("EEE", Locale.US)
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, -6)
    return (0..6).map { index ->
        val date = cal.time
        val key = keyFmt.format(date)
        val raw = usageByDate[key] ?: if (index == 6) todayMinutesFallback else 0L
        val mins = if (index == 6) max(raw, todayMinutesFallback) else raw
        cal.add(Calendar.DAY_OF_YEAR, 1)
        DailyChartBar(
            dateKey = key,
            dayLabel = dayFmt.format(date).take(3),
            minutes = mins.coerceAtLeast(0L),
        )
    }
}

@Composable
fun WeeklyUsageBarChart(
    bars: List<DailyChartBar>,
    dailyLimitMinutes: Long,
    topApps: List<AppRule>,
    strings: SafeNestStrings,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val overLimitColor = MaterialTheme.colorScheme.error
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val limitLineColor = MaterialTheme.colorScheme.outline

    val maxMinutes = remember(bars, dailyLimitMinutes) {
        val barMax = bars.maxOfOrNull { it.minutes } ?: 0L
        maxOf(60L, barMax, dailyLimitMinutes).toFloat()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(18.dp),
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.weeklyChartTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (dailyLimitMinutes > 0L) {
                Text(
                    text = "Goal ${BedtimeHelper.formatDuration(dailyLimitMinutes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
        ) {
            val barCount = bars.size.coerceAtLeast(1)
            val slotWidth = size.width / barCount
            val barWidth = slotWidth * 0.56f
            val chartHeight = size.height - 6.dp.toPx()

            if (dailyLimitMinutes > 0L) {
                val limitRatio = (dailyLimitMinutes.toFloat() / maxMinutes).coerceIn(0f, 1f)
                val y = chartHeight * (1f - limitRatio)
                drawLine(
                    color = limitLineColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                )
            }

            bars.forEachIndexed { index, bar ->
                val x = index * slotWidth + (slotWidth - barWidth) / 2f
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, chartHeight),
                    cornerRadius = CornerRadius(10f, 10f),
                )
                val ratio = (bar.minutes.toFloat() / maxMinutes).coerceIn(0f, 1f)
                val barH = (chartHeight * ratio).coerceAtLeast(if (bar.minutes > 0L) 6f else 0f)
                if (barH > 0f) {
                    val isOver = dailyLimitMinutes > 0L && bar.minutes >= dailyLimitMinutes
                    drawRoundRect(
                        color = if (isOver) overLimitColor else primaryColor,
                        topLeft = Offset(x, chartHeight - barH),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(10f, 10f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            bars.forEach { bar ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = bar.dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (bar.minutes > 0L) "${bar.minutes}m" else "0m",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }

        if (topApps.isNotEmpty()) {
            Text(
                text = strings.topAppsTitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            topApps.take(3).forEach { app ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = app.appLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = BedtimeHelper.formatDuration(app.usageMinutesToday),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (app.isLimitReached) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        } else {
            Text(
                text = strings.noDataYet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ParentPinDialog(
    title: String,
    prompt: String,
    confirmLabel: String,
    cancelLabel: String,
    errorText: String? = null,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    val valid = pin.length == 4 && pin.all { it.isDigit() }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(14.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { incoming ->
                        pin = incoming.filter { it.isDigit() }.take(4)
                    },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = !errorText.isNullOrBlank(),
                    supportingText = errorText?.takeIf { it.isNotBlank() }?.let { err ->
                        { Text(err, color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_pin_input"),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("parent_pin_cancel"),
            ) {
                Text(cancelLabel)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = valid,
                modifier = Modifier.testTag("parent_pin_confirm"),
            ) {
                Text(confirmLabel)
            }
        },
    )
}
