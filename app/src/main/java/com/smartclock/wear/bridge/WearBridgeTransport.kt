package com.smartclock.wear.bridge

interface WearBridgeTransport {
    suspend fun send(rawMessage: String)
    fun tag(): String = "unknown"
}
