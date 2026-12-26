package com.nova.codmoptimizer

import java.util.concurrent.TimeUnit

class DisplayService : IDisplayService.Stub() {
    private fun runCommand(vararg args: String): String {
        return try {
            val process = ProcessBuilder(args.toList()).redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroy()
                "ERROR: command timed out"
            } else {
                val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
                if (process.exitValue() == 0) output.ifEmpty { "OK" }
                else "ERROR: ${output.ifEmpty { "exit ${process.exitValue()}" }}"
            }
        } catch (e: Exception) { "ERROR: ${e.message}" }
    }

    private fun wm(vararg args: String): String =
        runCommand(*((listOf("/system/bin/wm", "size") + args).toTypedArray()))

    override fun getSize(): String = wm()
    override fun setSize(width: Int, height: Int): String {
        if (width !in 480..4096 || height !in 480..4096) return "ERROR: invalid size"
        return wm("${width}x${height}")
    }
    override fun resetSize(): String = wm("reset")

    override fun manageBackgroundApps(packageNames: Array<out String>, restrict: Boolean): String {
        val protected = setOf(BuildConfig.APPLICATION_ID, "com.nova.codmoptimizer",
            "com.activision.callofduty.shooter",
            "com.garena.game.codm", "com.vng.codmvn", "moe.shizuku.privileged.api",
            "com.huawei.powergenie", "com.huawei.systemmanager", "com.huawei.android.hwaps")
        val packages = packageNames.filter {
            it.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) &&
                it != BuildConfig.APPLICATION_ID &&
                it != "com.nova.codmoptimizer" &&
                it !in protected
        }.distinct()
        if (packages.isEmpty()) return "ERROR: no eligible packages"
        var appOpsOk = 0
        var forceStopped = 0
        val errors = mutableListOf<String>()
        for (pkg in packages) {
            val mode = if (restrict) "ignore" else "allow"
            val op1 = runCommand("/system/bin/cmd", "appops", "set", pkg, "RUN_IN_BACKGROUND", mode)
            val op2 = runCommand("/system/bin/cmd", "appops", "set", pkg, "RUN_ANY_IN_BACKGROUND", mode)
            if (!op1.startsWith("ERROR") || !op2.startsWith("ERROR")) appOpsOk++
            else if (errors.size < 4) errors.add("$pkg app-ops: ${op1.removePrefix("ERROR: ")}")
            if (restrict) {
                val stop = runCommand("/system/bin/am", "force-stop", "--user", "0", pkg)
                if (!stop.startsWith("ERROR")) forceStopped++
                else if (errors.size < 4) errors.add("$pkg force-stop: ${stop.removePrefix("ERROR: ")}")
            }
        }
        val summary = if (restrict)
            "Background restrictions applied to $appOpsOk/${packages.size} apps; force-stop requested for $forceStopped/${packages.size}."
        else "Background access restored for $appOpsOk/${packages.size} apps."
        return if (errors.isEmpty()) summary else summary + "\nSome commands were not supported:\n" + errors.joinToString("\n")
    }
}
