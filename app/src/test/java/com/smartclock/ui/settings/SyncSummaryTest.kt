package com.smartclock.ui.settings

import com.smartclock.data.sync.SyncResultStatus
import com.smartclock.data.sync.SyncState
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSummaryTest {
    @Test
    fun `current pending changes take precedence over historical success`() {
        val state = SyncState(lastResultStatus = SyncResultStatus.SUCCESS)
        assertTrue(syncSummary(true, false, 3, state).contains("3 条更改等待同步"))
        assertTrue(syncSummary(true, false, null, state).contains("正在检查"))
        assertTrue(syncSummary(true, false, 0, SyncState()).contains("尚未确认"))
    }

    @Test
    fun `local mode expired login and failures have actionable descriptions`() {
        val expired = SyncState(authenticationRequired = true)
        assertTrue(syncSummary(false, false, 0, expired).contains("登录后"))
        assertTrue(syncSummary(true, false, 0, expired).contains("重新登录"))
        assertTrue(syncSummary(true, false, 0, SyncState(lastResultStatus = SyncResultStatus.FAILURE)).contains("重试"))
    }
}
