package com.smartclock.wear.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class WearBridgeDebugReceiver : BroadcastReceiver() {

    @Inject lateinit var processor: WearBridgeMessageProcessor

    override fun onReceive(context: Context, intent: Intent) {
        val rawMessage = intent.getStringExtra(EXTRA_PAYLOAD_JSON).orEmpty()
        if (rawMessage.isBlank()) {
            Log.w(TAG, "missing payload json")
            return
        }
        val pending = goAsync()
        processor.accept(
            rawMessage = rawMessage,
            transport = object : WearBridgeTransport {
                override suspend fun send(rawMessage: String) {
                    Log.i(TAG, "debug reply: $rawMessage")
                }

                override fun tag(): String = "debug-broadcast"
            },
            onComplete = { pending.finish() }
        )
    }

    companion object {
        const val ACTION_DEBUG_BRIDGE = "com.smartclock.action.WEAR_BRIDGE_DEBUG"
        const val EXTRA_PAYLOAD_JSON = "payload_json"
        private const val TAG = "WearBridgeDebug"
    }
}
