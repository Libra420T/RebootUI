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
    val privilegeMode: PrivilegeMode = PrivilegeMode.UNKNOWN,
    val droppedAfterRestart: Boolean = false,
    val keepAliveApplied: Boolean = false
)

data class KeepAliveStepResult(
    val label: String,
    val success: Boolean,
    val detail: String
)

data class KeepAliveReport(
    val steps: List<KeepAliveStepResult>
) {
    val allSucceeded: Boolean get() = steps.isNotEmpty() && steps.all { it.success }
    val anySucceeded: Boolean get() = steps.any { it.success }
}

object ShizukuManager {

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE_PERMISSION = 4201
    private const val PREFS_NAME = "rebootui_shizuku_state"
    private const val KEY_LAST_RESTART_MS = "last_restart_ms"
    private const val KEY_DROPPED_AFTER_RESTART = "dropped_after_restart"
    private const val KEY_KEEP_ALIVE_APPLIED = "keep_alive_applied"
    private const val DROP_WINDOW_MS = 5 * 60 * 1000L
    private const val SURVIVED_WINDOW_MS = 4_000L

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
        val appCtx = context.applicationContext
        val installed = isShizukuInstalled(appCtx)
        val status = when {
            !installed -> ShizukuStatus.NOT_INSTALLED
            !Shizuku.pingBinder() -> ShizukuStatus.NOT_RUNNING
            Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> {
                ShizukuStatus.PERMISSION_DENIED
            }
            else -> ShizukuStatus.READY
        }

        val privilegeMode = if (status == ShizukuStatus.READY || status == ShizukuStatus.PERMISSION_DENIED) {
            resolvePrivilegeMode()
        } else {
            PrivilegeMode.UNKNOWN
        }

        val dropped = evaluateDropDetection(appCtx, status)
        val keepAliveApplied = prefs(appCtx).getBoolean(KEY_KEEP_ALIVE_APPLIED, false)
        val newState = ShizukuUiState(
            status = status,
            privilegeMode = privilegeMode,
            droppedAfterRestart = dropped,
            keepAliveApplied = keepAliveApplied
        )
        _state.value = newState
        return newState
    }

    fun dismissDropNotice(context: Context) {
        val prefs = prefs(context)
        prefs.edit()
            .putBoolean(KEY_DROPPED_AFTER_RESTART, false)
            .putLong(KEY_LAST_RESTART_MS, 0L)
            .apply()
        refreshState(context)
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

    suspend fun executeRestart(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val result = withUserService(appCtx) { service ->
            recordRestartAttempt(appCtx)
            val exitCode = service.restartSystemUi()
            if (exitCode != 0) {
                clearRestartAttempt(appCtx)
                throw RuntimeException("Restart exited with code $exitCode")
            }
        }
        if (result.isFailure) {
            val current = refreshState(appCtx)
            if (current.status == ShizukuStatus.READY) {
                clearRestartAttempt(appCtx)
            }
        }
        result
    }

    suspend fun applyKeepAliveFix(context: Context): Result<KeepAliveReport> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        withUserService(appCtx) { service ->
            val raw = service.applyKeepAliveFix().orEmpty()
            val report = parseKeepAliveReport(raw)
            if (report.allSucceeded) {
                prefs(appCtx).edit()
                    .putBoolean(KEY_KEEP_ALIVE_APPLIED, true)
                    .putBoolean(KEY_DROPPED_AFTER_RESTART, false)
                    .putLong(KEY_LAST_RESTART_MS, 0L)
                    .apply()
                refreshState(appCtx)
            }
            report
        }
    }

    private suspend fun <T> withUserService(
        context: Context,
        block: (ISystemUiService) -> T
    ): Result<T> {
        val current = refreshState(context)
        if (current.status != ShizukuStatus.READY) {
            return Result.failure(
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

        return try {
            withTimeout(5000L) {
                suspendCancellableCoroutine<Result<T>> { continuation ->
                    val connection = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                            try {
                                if (binder == null) {
                                    if (continuation.isActive) {
                                        continuation.resume(
                                            Result.failure(IllegalStateException("Null Shizuku binder"))
                                        )
                                    }
                                    return
                                }
                                val service = ISystemUiService.Stub.asInterface(binder)
                                val value = block(service)
                                if (continuation.isActive) {
                                    continuation.resume(Result.success(value))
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

    private fun evaluateDropDetection(context: Context, status: ShizukuStatus): Boolean {
        val prefs = prefs(context)
        val lastRestartMs = prefs.getLong(KEY_LAST_RESTART_MS, 0L)
        var dropped = prefs.getBoolean(KEY_DROPPED_AFTER_RESTART, false)

        if (lastRestartMs > 0L) {
            val elapsed = System.currentTimeMillis() - lastRestartMs
            when {
                status == ShizukuStatus.NOT_RUNNING && elapsed in 0L..DROP_WINDOW_MS -> {
                    dropped = true
                    prefs.edit()
                        .putBoolean(KEY_DROPPED_AFTER_RESTART, true)
                        .putBoolean(KEY_KEEP_ALIVE_APPLIED, false)
                        .putLong(KEY_LAST_RESTART_MS, 0L)
                        .apply()
                }
                status == ShizukuStatus.READY && elapsed > SURVIVED_WINDOW_MS -> {
                    prefs.edit().putLong(KEY_LAST_RESTART_MS, 0L).apply()
                }
                elapsed > DROP_WINDOW_MS -> {
                    prefs.edit().putLong(KEY_LAST_RESTART_MS, 0L).apply()
                }
            }
        }
        return dropped
    }

    private fun recordRestartAttempt(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LAST_RESTART_MS, System.currentTimeMillis())
            .apply()
    }

    private fun clearRestartAttempt(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LAST_RESTART_MS, 0L)
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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

    private fun parseKeepAliveReport(raw: String): KeepAliveReport {
        val labelMap = mapOf(
            "adb_enabled" to "Keep USB debugging enabled",
            "usb_mode" to "Default USB mode: Charging / No data",
            "doze_whitelist" to "Exempt Shizuku from Doze"
        )
        val steps = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                val parts = line.split("|", limit = 3)
                val key = parts.getOrNull(0).orEmpty()
                val exitCode = parts.getOrNull(1)?.toIntOrNull() ?: -1
                val detail = parts.getOrNull(2).orEmpty()
                val label = labelMap[key] ?: key
                KeepAliveStepResult(
                    label = label,
                    success = exitCode == 0,
                    detail = if (exitCode == 0) {
                        "Applied"
                    } else {
                        detail.ifBlank { "Blocked or exited with code $exitCode" }
                    }
                )
            }
            .toList()
        return KeepAliveReport(steps)
    }
}