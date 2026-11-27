package com.smartclock.wear.bridge

import android.app.Activity
import android.util.Log
import com.huawei.wearengine.HiWear
import com.huawei.wearengine.auth.AuthCallback
import com.huawei.wearengine.auth.Permission
import dagger.hilt.android.scopes.ActivityScoped
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Singleton
class WearBridgePermissionState @Inject constructor()

@ActivityScoped
class WearBridgePermissionCoordinator @Inject constructor() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun requestDeviceManagerPermission(
        activity: Activity,
        onResult: (Boolean) -> Unit
    ) {
        val authClient = HiWear.getAuthClient(activity)
        authClient.requestPermission(
            object : AuthCallback {
                override fun onOk(permissions: Array<Permission>) {
                    onResult(true)
                }

                override fun onCancel() {
                    onResult(false)
                }
            },
            Permission.DEVICE_MANAGER
        ).addOnFailureListener { error ->
            Log.w(TAG, "requestPermission failed", error)
            onResult(false)
        }
    }

    fun checkDeviceManagerPermission(
        activity: Activity,
        onResult: (Boolean) -> Unit
    ) {
        scope.launch {
            val granted = runCatching {
                HiWear.getAuthClient(activity)
                    .checkPermission(Permission.DEVICE_MANAGER)
                    .awaitHmf()
            }.getOrDefault(false)
            onResult(granted)
        }
    }

    companion object {
        private const val TAG = "WearBridgePermission"
    }
}
