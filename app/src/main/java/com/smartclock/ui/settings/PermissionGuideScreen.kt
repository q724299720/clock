package com.smartclock.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.smartclock.ui.alarm.AlarmViewModel
import com.smartclock.ui.alarm.AlarmSaveState
import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import com.smartclock.util.TimeFormat
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartclock.ui.component.PermissionGuideCard

@Composable
fun PermissionGuideScreen(
    onDone: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
    alarmVm: AlarmViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = vm.uiState.collectAsStateWithLifecycle().value
    val saveState = alarmVm.saveState.collectAsStateWithLifecycle().value
    var testPendingUntil by rememberSaveable { mutableStateOf(0L) }
    var testMessage by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(saveState) {
        when (val result = saveState) {
            AlarmSaveState.Success -> if (testPendingUntil > 0L) {
                testMessage = "测试提醒已安排在 ${TimeFormat.full(testPendingUntil)}。请锁屏等待，确认实际收到响铃；权限检查通过不代表测试通过。"
            }
            is AlarmSaveState.Error -> {
                testMessage = "${result.message}；请先检查提醒列表是否已有测试提醒，避免重复创建。"
                testPendingUntil = 0L
            }
            else -> Unit
        }
    }
    LaunchedEffect(testPendingUntil) {
        if (testPendingUntil > 0L) {
            delay((testPendingUntil - System.currentTimeMillis()).coerceAtLeast(0L))
            testPendingUntil = 0L
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshPermissionChecks()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("首次使用引导", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "按下面步骤检查系统设置。你可以先进入应用，但未开启的项目可能影响提醒。",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
                )

                Text("1. 先确保能收到提醒", style = MaterialTheme.typography.titleLarge)
                PermissionStep(
                    state.exactAlarm,
                    "用于准时触发；未开启时可能延迟。",
                    onFix = { openExactAlarmSettingsGuide(context) }
                )
                PermissionStep(
                    state.notifications,
                    "用于显示提醒通知和操作按钮；关闭后可能看不到提醒。",
                    onFix = { openNotificationSettingsGuide(context) }
                )
                Text("2. 选择提醒的显示方式", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 16.dp))
                PermissionStep(
                    state.fullScreenIntent,
                    "用于锁屏时显示全屏提醒；未开启时可能仅显示通知。",
                    onFix = { openFullScreenIntentSettingsGuide(context) }
                )
                PermissionStep(
                    state.overlay,
                    "用于系统允许时在其他应用上方显示提醒。未开启时仍可尝试通知或全屏提醒。",
                    onFix = { openOverlaySettingsGuide(context) }
                )
                Text("3. 减少后台限制", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 16.dp))
                PermissionStep(
                    state.batteryOptimization,
                    "电池优化可能限制后台运行。部分手机还需在系统中允许自启动，请用下方测试确认。",
                    onFix = { openBatteryOptimizationSettingsGuide(context) }
                )

                Text("4. 实际测试一次", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 16.dp))
                Text("点击后创建一条 30 秒后响铃的一次性提醒，使用后可在提醒列表删除；登录模式下按普通提醒同步。")
                Button(
                    enabled = saveState != AlarmSaveState.Saving && testPendingUntil == 0L && !state.permissionChecksLoading,
                    onClick = {
                        testPendingUntil = System.currentTimeMillis() + 30_000L
                        testMessage = "正在安排测试提醒…"
                        alarmVm.save(Alarm(
                            userId = 0L,
                            type = AlarmType.ONCE,
                            title = "测试提醒（使用后可删除）",
                            triggerTime = testPendingUntil,
                            snoozeMinutes = 0
                        ))
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Text(if (testPendingUntil > 0L) "等待测试提醒" else "30 秒后测试响铃")
                }
                testMessage?.let {
                    Text(it, modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }

                if (state.missingChecks.isEmpty()) {
                    Text(
                        "系统权限已开启，请再通过实际响铃确认效果。",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { vm.completePermissionGuide(onDone) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.missingChecks.isEmpty()) "开始使用" else "继续进入应用")
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                ) {
                    Text("打开应用详情")
                }
            }
        }
    }
}

@Composable
private fun PermissionStep(check: PermissionCheck, explanation: String, onFix: () -> Unit) {
    Text(explanation, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 12.dp))
    PermissionGuideCard(
        permission = check.title,
        granted = check.granted,
        onFix = onFix,
        modifier = Modifier.fillMaxWidth()
    )
}

private fun openExactAlarmSettingsGuide(context: android.content.Context) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        } else {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }
}

private fun openNotificationSettingsGuide(context: android.content.Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        )
    }
}

private fun openFullScreenIntentSettingsGuide(context: android.content.Context) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:${context.packageName}")
                )
            )
        } else {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
    }
}

private fun openOverlaySettingsGuide(context: android.content.Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        )
    }
}

private fun openBatteryOptimizationSettingsGuide(context: android.content.Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}
