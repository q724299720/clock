package com.smartclock.data.remote.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenRefreshPolicyTest {

    @Test
    fun `refreshes when access token is within the safety window`() {
        val now = 1_000_000L

        assertTrue(TokenRefreshPolicy.shouldRefresh(now + 30_000L, now))
    }

    @Test
    fun `does not refresh when access token has enough lifetime`() {
        val now = 1_000_000L

        assertFalse(TokenRefreshPolicy.shouldRefresh(now + 120_000L, now))
    }

    @Test
    fun `does not refresh when expiry metadata is unavailable`() {
        assertFalse(TokenRefreshPolicy.shouldRefresh(null, nowMillis = 1_000_000L))
    }
}
