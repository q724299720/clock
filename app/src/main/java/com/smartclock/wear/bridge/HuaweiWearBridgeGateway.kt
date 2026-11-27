package com.smartclock.wear.bridge

import android.content.Context
import android.util.Log
import com.huawei.wearengine.HiWear
import com.huawei.wearengine.auth.Permission
import com.huawei.wearengine.device.Device
import com.huawei.wearengine.device.DeviceClient
import com.huawei.wearengine.p2p.Message
import com.huawei.wearengine.p2p.P2pClient
import com.huawei.wearengine.p2p.Receiver
import com.huawei.wearengine.p2p.SendCallback
import com.smartclock.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.text.Charsets.UTF_8
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Singleton
class HuaweiWearBridgeGateway @Inject constructor(
    @ApplicationContext private val context: Context,
    private val processor: WearBridgeMessageProcessor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registeredReceivers = ConcurrentHashMap<String, Receiver>()
    private val authClient by lazy { HiWear.getAuthClient(context) }
    private val deviceClient by lazy { HiWear.getDeviceClient(context) }
    private val p2pClient by lazy {
        HiWear.getP2pClient(context)
            .setPeerPkgName(BuildConfig.WEAR_PEER_PACKAGE)
            .setPeerFingerPrint(normalizeFingerprint(BuildConfig.WEAR_PEER_FINGERPRINT))
    }

    fun start() {
        scope.launch {
            refreshRegistration()
        }
    }

    suspend fun refreshRegistration(): Int {
        if (!hasDeviceManagerPermission()) {
            Log.i(TAG, "DEVICE_MANAGER permission not granted yet")
            return 0
        }

        val bonded = runCatching { deviceClient.getBondedDevices().awaitHmf() }
            .onFailure { Log.w(TAG, "getBondedDevices failed", it) }
            .getOrDefault(emptyList())

        val eligible = bonded.filter { device ->
            device.isConnected() &&
                device.getP2pCapability() != Device.DEVICE_CAPABILITY_NOT_SUPPORT
        }

        val validKeys = HashSet<String>()
        eligible.forEach { device ->
            val key = device.getUuid().orEmpty()
            if (key.isBlank()) {
                return@forEach
            }
            validKeys += key
            if (registeredReceivers.containsKey(key)) {
                return@forEach
            }
            val installed = runCatching {
                p2pClient.isAppInstalled(device, BuildConfig.WEAR_PEER_PACKAGE).awaitHmf()
            }.getOrDefault(false)
            if (!installed) {
                Log.i(TAG, "watch app not installed on ${device.getName()} (${device.getUuid()})")
                return@forEach
            }

            val receiver = Receiver { message ->
                handleIncoming(device, message)
            }
            runCatching {
                p2pClient.registerReceiver(device, receiver).awaitHmf()
            }.onSuccess {
                registeredReceivers[key] = receiver
                Log.i(TAG, "registered receiver for ${device.getName()} (${device.getUuid()})")
            }.onFailure { error ->
                Log.w(TAG, "registerReceiver failed for ${device.getName()} (${device.getUuid()})", error)
            }
        }

        val staleKeys = registeredReceivers.keys.filter { it !in validKeys }
        staleKeys.forEach { key ->
            val receiver = registeredReceivers.remove(key) ?: return@forEach
            runCatching { p2pClient.unregisterReceiver(receiver).awaitHmf() }
                .onFailure { Log.w(TAG, "unregisterReceiver failed for stale device $key", it) }
        }
        return registeredReceivers.size
    }

    private fun handleIncoming(device: Device, message: Message) {
        val payload = message.getData()?.toString(UTF_8)
        if (payload.isNullOrBlank()) {
            Log.w(TAG, "ignored empty payload from ${device.getUuid()}")
            return
        }
        processor.accept(
            rawMessage = payload,
            transport = object : WearBridgeTransport {
                override suspend fun send(rawMessage: String) {
                    sendToDevice(device, rawMessage)
                }

                override fun tag(): String = device.getUuid().orEmpty()
            }
        )
    }

    private suspend fun sendToDevice(device: Device, rawMessage: String) {
        val sendTask = p2pClient.send(
            device,
            Message.Builder()
                .setPayload(rawMessage.toByteArray(UTF_8))
                .build(),
            object : SendCallback {
                override fun onSendResult(code: Int) {
                    if (code != 0) {
                        Log.w(TAG, "send result=$code device=${device.getUuid()}")
                    }
                }

                override fun onSendProgress(progress: Long) {
                    // Text payloads are small; progress callbacks are not useful here.
                }
            }
        )
        sendTask.awaitHmf()
    }

    private suspend fun hasDeviceManagerPermission(): Boolean =
        runCatching { authClient.checkPermission(Permission.DEVICE_MANAGER).awaitHmf() }
            .getOrDefault(false)

    private fun normalizeFingerprint(value: String): String =
        value.replace(":", "").replace(" ", "").trim().uppercase()

    companion object {
        private const val TAG = "HuaweiWearBridge"
    }
}
