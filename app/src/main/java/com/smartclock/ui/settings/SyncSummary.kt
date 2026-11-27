package com.smartclock.ui.settings

import com.smartclock.data.sync.SyncResultStatus
import com.smartclock.data.sync.SyncState

internal fun syncSummary(loggedIn: Boolean, syncing: Boolean, pendingChanges: Int?, state: SyncState): String = when {
    !loggedIn -> "列表中的提醒保存在本机。登录后可开启云同步。"
    state.authenticationRequired -> "本机提醒仍保留，云同步需要重新登录。"
    syncing -> "正在同步，本机提醒可继续使用。"
    pendingChanges == null -> "正在检查本机待同步更改。"
    pendingChanges > 0 -> "已保存在本机，$pendingChanges 条更改等待同步。请连接网络后点击立即同步。"
    state.lastResultStatus == SyncResultStatus.FAILURE || state.lastResultStatus == SyncResultStatus.PARTIAL ->
        "本机暂无待上传提醒更改，但上次云同步未完成。请检查网络后重试。"
    state.lastResultStatus == SyncResultStatus.SUCCESS -> "本机暂无待上传提醒更改，上次云同步成功。"
    else -> "本机暂无待上传提醒更改，尚未确认云端状态。请点击立即同步。"
}
