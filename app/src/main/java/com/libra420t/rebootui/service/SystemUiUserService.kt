package com.libra420t.rebootui.service

import android.os.Process
import androidx.annotation.Keep
import com.libra420t.rebootui.ISystemUiService
import kotlin.system.exitProcess

@Keep
class SystemUiUserService : ISystemUiService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun restartSystemUi(): Int {
        val commands = if (Process.myUid() == 0) {
            listOf(
                arrayOf("am", "crash", "com.android.systemui"),
                arrayOf("pkill", "-f", "com.android.systemui")
            )
        } else {
            listOf(
                arrayOf("am", "crash", "com.android.systemui")
            )
        }

        var lastExitCode = -1
        for (command in commands) {
            try {
                val process = Runtime.getRuntime().exec(command)
                lastExitCode = process.waitFor()
                if (lastExitCode == 0) return 0
            } catch (_: Exception) {
                lastExitCode = -1
            }
        }
        return lastExitCode
    }
}