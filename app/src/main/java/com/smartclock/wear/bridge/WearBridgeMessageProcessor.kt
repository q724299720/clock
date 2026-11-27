package com.smartclock.wear.bridge

import android.util.Log
import com.smartclock.wear.dto.WearJson
import com.smartclock.wear.dto.WearRpcAck
import com.smartclock.wear.dto.WearRpcCodes
import com.smartclock.wear.dto.WearRpcRequest
import com.smartclock.wear.dto.WearRpcResult
import com.smartclock.wear.router.WearBridgeRouter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Singleton
class WearBridgeMessageProcessor @Inject constructor(
    private val router: WearBridgeRouter
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun accept(
        rawMessage: String,
        transport: WearBridgeTransport,
        onComplete: (() -> Unit)? = null
    ) {
        scope.launch {
            try {
                val request = runCatching { WearJson.decodeFromString<WearRpcRequest>(rawMessage) }
                    .getOrElse { error ->
                        Log.w(TAG, "decode failed for ${transport.tag()}", error)
                        transport.send(
                            WearJson.encodeToString(
                                WearRpcResult(
                                    rid = "",
                                    ok = false,
                                    cd = WearRpcCodes.INVALID_REQUEST,
                                    msg = error.message ?: "decode failed"
                                )
                            )
                        )
                        return@launch
                    }

                transport.send(WearJson.encodeToString(WearRpcAck(rid = request.rid)))
                val result = router.route(request)
                transport.send(WearJson.encodeToString(result))
            } catch (error: Throwable) {
                Log.e(TAG, "bridge processing failed for ${transport.tag()}", error)
                transport.send(
                    WearJson.encodeToString(
                        WearRpcResult(
                            rid = "",
                            ok = false,
                            cd = WearRpcCodes.FAILED,
                            msg = error.message ?: "bridge failure"
                        )
                    )
                )
            } finally {
                onComplete?.invoke()
            }
        }
    }

    companion object {
        private const val TAG = "WearBridge"
    }
}
