package com.libra420t.rebootui

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.libra420t.rebootui.service.SystemUiUserService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

enum class ShizukuStatus {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_DENIED,
    READY
}

enum class PrivilegeMode {
    UNKNOWN,
    ADB_SHELL,
    ROOT
}

data class ShizukuUiState(
    val status: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val privilegeMode: PrivilegeMode = PrivilegeMode.UNKNOWN
)

object ShizukuManager {

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE_PERMISSION = 4201

    private val _state = MutableStateFlow(ShizukuUiState())
    val state: StateFlow<ShizukuUiState> = _state.asStateFlow()

    @Volatile
    private var listenersRegistered = false
    private var appContext: Context? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        appContext?.let { refreshState(it) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        appContext?.let { refreshState(it) }
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
            if (requestCode == REQUEST_CODE_PERMISSION) {
                appContext?.let { refreshState(it) }
            }
        }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!listenersRegistered) {
            listenersRegistered = true
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        refreshState(context.applicationContext)
    }

    fun refreshState(context: Context): ShizukuUiState {
        val installed = isShizukuInstalled(context)
        val newState = when {
            !installed -> ShizukuUiState(ShizukuStatus.NOT_INSTALLED, PrivilegeMode.UNKNOWN)
            !Shizuku.pingBinder() -> ShizukuUiState(ShizukuStatus.NOT_RUNNING, PrivilegeMode.UNKNOWN)
            Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> {
                ShizukuUiState(ShizukuStatus.PERMISSION_DENIED, resolvePrivilegeMode())
            }
            else -> ShizukuUiState(ShizukuStatus.READY, resolvePrivilegeMode())
        }
        _state.value = newState
        return newState
    }

    fun requestPermission() {
        if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
            Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
        }
    }

    fun isShizukuInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun resolvePrivilegeMode(): PrivilegeMode {
        return try {
            when (Shizuku.getUid()) {
                0 -> PrivilegeMode.ROOT
                2000 -> PrivilegeMode.ADB_SHELL
                else -> PrivilegeMode.UNKNOWN
            }
        } catch (_: Exception) {
            PrivilegeMode.UNKNOWN
        }
    }

    suspend fun executeRestart(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        val current = refreshState(context)
        if (current.status != ShizukuStatus.READY) {
            return@withContext Result.failure(
                IllegalStateException("Shizuku is not ready (${current.status.name})")
            )
        }

        val serviceArgs = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, SystemUiUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("sysui_service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        try {
            withTimeout(5000L) {
                suspendCancellableCoroutine<Result<Unit>> { continuation ->
                    val connection = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                            try {
                                val service = ISystemUiService.Stub.asInterface(binder)
                                val exitCode = service.restartSystemUi()
                                if (continuation.isActive) {
                                    if (exitCode == 0) {
                                        continuation.resume(Result.success(Unit))
                                    } else {
                                        continuation.resume(
                                            Result.failure(RuntimeException("Restart exited with code $exitCode"))
                                        )
                                    }
                                }
                            } catch (e: Exception) {
                                if (continuation.isActive) {
                                    continuation.resume(Result.failure(e))
                                }
                            } finally {
                                runCatching { Shizuku.unbindUserService(serviceArgs, this, true) }
                            }
                        }

                        override fun onServiceDisconnected(name: ComponentName?) {
                            if (continuation.isActive) {
                                continuation.resume(
                                    Result.failure(IllegalStateException("UserService disconnected"))
                                )
                            }
                        }
                    }

                    continuation.invokeOnCancellation {
                        runCatching { Shizuku.unbindUserService(serviceArgs, connection, true) }
                    }

                    Shizuku.bindUserService(serviceArgs, connection)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}