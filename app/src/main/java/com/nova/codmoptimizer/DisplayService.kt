package com.nova.codmoptimizer

import android.os.Process
import java.util.concurrent.TimeUnit

class DisplayService : IDisplayService.Stub() {
    private fun wm(vararg args: String): String {
        return try {
            val p = ProcessBuilder(listOf("/system/bin/wm", "size") + args)
                .redirectErrorStream(true).start()
            if (!p.waitFor(4, TimeUnit.SECONDS)) {
                p.destroy()
                "ERROR: command timed out"
            } else {
                val out = p.inputStream.bufferedReader().use { it.readText() }.trim()
                if (p.exitValue() == 0) out.ifEmpty { "OK" } else "ERROR: $out"
            }
        } catch (e: Exception) { "ERROR: ${e.message}" }
    }
    override fun getSize(): String = wm()
    override fun setSize(width: Int, height: Int): String {
        if (width !in 480..4096 || height !in 480..4096) return "ERROR: invalid size"
        return wm("${width}x${height}")
    }
    override fun resetSize(): String = wm("reset")
}
