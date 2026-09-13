package com.smartclock.data.remote.api

internal object TokenRefreshPolicy {
    private const val ACCESS_TOKEN_REFRESH_SKEW_MILLIS = 60_000L

    fun shouldRefresh(expiresAtMillis: Long?, nowMillis: Long): Boolean =
        expiresAtMillis != null && expiresAtMillis - nowMillis <= ACCESS_TOKEN_REFRESH_SKEW_MILLIS
}
