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
            val (exitCode, _) = runCommand(command)
            lastExitCode = exitCode
            if (exitCode == 0) return 0
        }
        return lastExitCode
    }

    override fun applyKeepAliveFix(): String {
        val adbResult = runCommand(arrayOf("settings", "put", "global", "adb_enabled", "1"))

        var usbResult = runCommand(arrayOf("svc", "usb", "setScreenUnlockedFunctions", "none"))
        if (usbResult.first != 0) {
            usbResult = runCommand(arrayOf("svc", "usb", "setScreenUnlockedFunctions"))
        }

        val dozeResult = runCommand(
            arrayOf("dumpsys", "deviceidle", "whitelist", "+moe.shizuku.privileged.api")
        )

        return listOf(
            formatEntry("adb_enabled", adbResult),
            formatEntry("usb_mode", usbResult),
            formatEntry("doze_whitelist", dozeResult)
        ).joinToString("\n")
    }

    private fun runCommand(command: Array<String>): Pair<Int, String> {
        return try {
            val process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            val firstLine = output.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
                .take(120)
            exitCode to firstLine
        } catch (e: Exception) {
            -1 to (e.message ?: "Execution failed").take(120)
        }
    }

    private fun formatEntry(key: String, result: Pair<Int, String>): String {
        val sanitizedDetail = result.second
            .replace("\n", " ")
            .replace("|", "/")
        return "$key|${result.first}|$sanitizedDetail"
    }
}