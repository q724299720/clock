package com.smartclock.service

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.smartclock.util.TimeFormat
import com.smartclock.util.tomorrowReminderAt
import dagger.hilt.android.AndroidEntryPoint
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class AlarmScreenState(
    val alarmId: Long = 0L,
    val title: String = "闹钟",
    val note: String? = null,
    val snoozeMinutes: Int = 5
)

@AndroidEntryPoint
class FullScreenAlarmActivity : ComponentActivity() {

    private var uiState by mutableStateOf(AlarmScreenState())

    private val alertStoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val stoppedAlarmId = intent?.getLongExtra(AlarmAlertService.EXTRA_ALARM_ID, 0L) ?: 0L
            if (stoppedAlarmId == uiState.alarmId) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager)
                .requestDismissKeyguard(this, null)
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)

        super.onCreate(savedInstanceState)
        applyIntent(intent)
        registerAlertStoppedReceiver()

        setContent {
            // Prevent accidental dismissal via system back gesture while half-asleep.
            BackHandler(enabled = true) { /* intentionally ignored */ }
            AlarmScreen(
                title = uiState.title,
                note = uiState.note,
                snoozeMinutes = uiState.snoozeMinutes,
                onClose = ::dismissAlarm,
                onSnooze = ::snoozeAlarm,
                onSnoozeTomorrow = ::snoozeUntilTomorrow
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    private fun applyIntent(intent: Intent?) {
        val alarmId = intent?.getLongExtra(AlarmAlertService.EXTRA_ALARM_ID, 0L) ?: 0L
        val title = intent?.getStringExtra(AlarmAlertService.EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "闹钟"
        val note = intent?.getStringExtra(AlarmAlertService.EXTRA_NOTE)?.trim()?.takeIf { it.isNotEmpty() }
        val snoozeMinutes = intent?.getIntExtra(AlarmAlertService.EXTRA_SNOOZE_MINUTES, 5)
            ?.coerceAtLeast(0) ?: 5
        uiState = AlarmScreenState(
            alarmId = alarmId,
            title = title,
            note = note,
            snoozeMinutes = snoozeMinutes
        )
    }

    private fun dismissAlarm() {
        AlarmAlertService.dismiss(this, uiState.alarmId)
        finish()
    }

    private fun snoozeAlarm(minutes: Int) {
        AlarmAlertService.snooze(this, uiState.alarmId, minutes)
    }

    private fun snoozeUntilTomorrow(triggerAt: Long) {
        AlarmAlertService.snooze(this, uiState.alarmId, 0, deferUntil = triggerAt)
    }

    private fun registerAlertStoppedReceiver() {
        val filter = IntentFilter(AlarmAlertService.ACTION_ALERT_STOPPED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(alertStoppedReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(alertStoppedReceiver, filter)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(alertStoppedReceiver) }
        super.onDestroy()
    }
}

@Composable
private fun AlarmScreen(
    title: String,
    note: String?,
    snoozeMinutes: Int,
    onClose: () -> Unit,
    onSnooze: (Int) -> Unit,
    onSnoozeTomorrow: (Long) -> Unit
) {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay((60_000L - value % 60_000L).coerceAtLeast(1L))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF08101F),
                        Color(0xFF101B30),
                        Color(0xFF0B1220)
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            Text(
                text = "提醒响铃",
                color = Color.White.copy(alpha = 0.74f),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = TimeFormat.hhmm(now),
                color = Color.White,
                fontSize = 64.sp,
                lineHeight = 68.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp)
            )

            if (!note.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.09f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "备注",
                            color = Color.White.copy(alpha = 0.62f),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = note,
                            color = Color.White.copy(alpha = 0.94f),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = "当前闹钟正在响铃",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.White.copy(alpha = 0.06f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (snoozeMinutes > 0) {
                        Button(
                            onClick = { onSnooze(snoozeMinutes) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("$snoozeMinutes 分钟后提醒")
                        }
                        Text(
                            text = "稍后提醒",
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            listOf(10, 30).filter { it != snoozeMinutes }.forEach { minutes ->
                                Button(
                                    onClick = { onSnooze(minutes) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White.copy(alpha = 0.10f),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("${minutes} 分钟")
                                }
                            }
                        }
                        val tomorrowAt = tomorrowReminderAt(now)
                        Button(
                            onClick = { onSnoozeTomorrow(tomorrowAt) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.10f),
                                contentColor = Color.White
                            )
                        ) {
                            Text("明天 ${TimeFormat.full(tomorrowAt)} 提醒")
                        }
                    }

                    SlideToDismissBar(
                        onDismiss = onClose,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SlideToDismissBar(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val thumbSize = 54.dp
    val trackPadding = 5.dp
    val thumbSizePx = with(density) { thumbSize.toPx() }
    val trackPaddingPx = with(density) { trackPadding.toPx() }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val maxDragPx = (trackWidthPx - thumbSizePx - trackPaddingPx * 2f).coerceAtLeast(1f)
    val offsetPx = remember { Animatable(0f) }
    var dismissed by remember { mutableStateOf(false) }

    val progress = (offsetPx.value / maxDragPx).coerceIn(0f, 1f)

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = Color.White.copy(alpha = 0.14f + 0.12f * progress),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
        modifier = modifier
            .height(64.dp)
            .semantics { contentDescription = "右滑关闭闹钟" }
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(trackPadding)
        ) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "右滑关闭闹钟",
                    color = Color.White.copy(alpha = (0.92f - progress * 0.9f).coerceAtLeast(0f)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = (0.72f - progress * 0.7f).coerceAtLeast(0f)),
                    modifier = Modifier.size(18.dp)
                )
            }

            Surface(
                shape = CircleShape,
                color = Color.White,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(offsetPx.value.roundToInt(), 0) }
                    .size(thumbSize)
                    .pointerInput(maxDragPx) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, dragAmount ->
                                if (dismissed) return@detectHorizontalDragGestures
                                val next = (offsetPx.value + dragAmount).coerceIn(0f, maxDragPx)
                                scope.launch { offsetPx.snapTo(next) }
                            },
                            onDragEnd = {
                                if (dismissed) return@detectHorizontalDragGestures
                                if (offsetPx.value >= maxDragPx * 0.72f) {
                                    dismissed = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    scope.launch {
                                        offsetPx.animateTo(maxDragPx, spring())
                                        onDismiss()
                                    }
                                } else {
                                    scope.launch { offsetPx.animateTo(0f, spring()) }
                                }
                            },
                            onDragCancel = {
                                if (!dismissed) {
                                    scope.launch { offsetPx.animateTo(0f, spring()) }
                                }
                            }
                        )
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.AlarmOff,
                        contentDescription = "关闭",
                        tint = Color(0xFF08101F),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
