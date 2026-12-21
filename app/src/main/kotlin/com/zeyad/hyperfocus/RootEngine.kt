package com.zeyad.hyperfocus

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

data class Telemetry(
    val mode: String = "auto",
    val activeProfile: String = "balanced",
    val fgPkg: String = "",
    val activePkg: String = "",
    val tempDc: Int = 320,
    val p6CurKHz: Int = 0,
    val p6MaxKHz: Int = 0,
    val p0CurKHz: Int = 0,
    val p0MaxKHz: Int = 0,
    val gpuCurKHz: Int = 0,
    val gpuMaxKHz: Int = 0,
    val gpuLoad: Int = 0,
    val uclampMin: String = "10",
    val bgThrottle: Boolean = true,
    val gameMode: Boolean = true,
    val thermalGuard: Boolean = true,
    val thermalLimitDc: Int = 430,
    val gpuLevel: Int = 2,
    val daemonRunning: Boolean = false,
    val rootGranted: Boolean = false,
    val moduleInstalled: Boolean = false
)

object RootEngine {

    private const val CTL = "/data/adb/modules/hyperfocus_g100/bin/hyperfocus_ctl.sh"

    fun execSu(command: String): Pair<Int, String> {
        return try {
            val proc = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            val code = proc.waitFor()
            code to out.trim()
        } catch (t: Throwable) {
            -1 to (t.message ?: "su failed")
        }
    }

    fun fetchTelemetry(): Telemetry {
        val (code, out) = execSu(
            """
            if [ -x "$CTL" ]; then
              echo "MOD=1"
              sh "$CTL" status-json
            else
              echo "MOD=0"
              T=${'$'}(cat /sys/class/power_supply/battery/temp 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}T" ] && T=320
              P6C=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_cur_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P6C" ] && P6C=0
              P6M=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/cpuinfo_max_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P6M" ] && P6M=0
              P0C=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P0C" ] && P0C=0
              P0M=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_max_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P0M" ] && P0M=0
              GL=${'$'}(cat /sys/module/ged/parameters/gpu_loading 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}GL" ] && GL=0
              UC=${'$'}(cat /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null | tr -d '\n\r')
              printf '{"mode":"standalone","active_profile":"direct","fg_pkg":"","active_pkg":"","temp_dc":%s,"p6_cur":%s,"p6_max":%s,"p0_cur":%s,"p0_max":%s,"gpu_cur":0,"gpu_max":0,"gpu_load":%s,"uclamp_min":"%s","bg_throttle":1,"game_mode":1,"thermal_guard":1,"thermal_limit":430,"gpu_level":2,"daemon":0}\n' "${'$'}T" "${'$'}P6C" "${'$'}P6M" "${'$'}P0C" "${'$'}P0M" "${'$'}GL" "${'$'}UC"
            fi
            """.trimIndent()
        )
        if (code != 0 || out.isEmpty()) return Telemetry(rootGranted = false)
        val lines = out.lines()
        val modInstalled = lines.firstOrNull()?.contains("MOD=1") == true
        val jsonLine = lines.lastOrNull { it.trim().startsWith("{") } ?: return Telemetry(rootGranted = true, moduleInstalled = modInstalled)
        return try {
            val j = JSONObject(jsonLine)
            Telemetry(
                mode = j.optString("mode", "auto"),
                activeProfile = j.optString("active_profile", "balanced"),
                fgPkg = j.optString("fg_pkg", ""),
                activePkg = j.optString("active_pkg", ""),
                tempDc = j.optInt("temp_dc", 320),
                p6CurKHz = j.optInt("p6_cur", 0),
                p6MaxKHz = j.optInt("p6_max", 0),
                p0CurKHz = j.optInt("p0_cur", 0),
                p0MaxKHz = j.optInt("p0_max", 0),
                gpuCurKHz = j.optInt("gpu_cur", 0),
                gpuMaxKHz = j.optInt("gpu_max", 0),
                gpuLoad = j.optInt("gpu_load", 0),
                uclampMin = j.optString("uclamp_min", "10"),
                bgThrottle = j.optInt("bg_throttle", 1) == 1,
                gameMode = j.optInt("game_mode", 1) == 1,
                thermalGuard = j.optInt("thermal_guard", 1) == 1,
                thermalLimitDc = j.optInt("thermal_limit", 430),
                gpuLevel = j.optInt("gpu_level", 2),
                daemonRunning = j.optInt("daemon", 0) == 1,
                rootGranted = true,
                moduleInstalled = modInstalled
            )
        } catch (_: Throwable) {
            Telemetry(rootGranted = true, moduleInstalled = modInstalled)
        }
    }

    fun setMode(mode: String) {
        val safeMode = when (mode) {
            "auto", "performance", "balanced", "powersave" -> mode
            else -> "balanced"
        }
        execSu(
            """
            if [ -x "$CTL" ]; then
              sh "$CTL" set-mode "$safeMode"
            else
              if [ "$safeMode" = "performance" ]; then
                echo 65 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null
                echo 1 > /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null
                echo 20 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
                echo 1 > /sys/module/ged/parameters/ged_boost_enable 2>/dev/null
                echo 1 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
                echo 1 > /sys/kernel/fpsgo/common/fpsgo_enable 2>/dev/null
              else
                echo 10 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null
                echo 50 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
                echo 0 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
              fi
            fi
            """.trimIndent()
        )
    }

    fun setOption(key: String, value: String) {
        execSu("""[ -x "$CTL" ] && sh "$CTL" set-opt "$key" "$value" """)
    }

    fun boostCurrentForegroundNow(): String {
        val (_, out) = execSu(
            """
            FG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | sed -n 's/.* \([a-zA-Z0-9._]*\)\/.*/\1/p')
            if [ -n "${'$'}FG" ] && [ "${'$'}FG" != "com.zeyad.hyperfocus" ]; then
              if [ -x "$CTL" ]; then
                sh "$CTL" apply gaming "${'$'}FG"
              else
                PID=${'$'}(pidof "${'$'}FG" 2>/dev/null | awk '{print ${'$'}1}')
                [ -n "${'$'}PID" ] && renice -n -10 -p "${'$'}PID" >/dev/null 2>&1
                echo 70 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null
                echo 20 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
                cmd game mode performance "${'$'}FG" >/dev/null 2>&1
              fi
              echo "${'$'}FG"
            else
              echo ""
            fi
            """.trimIndent()
        )
        return out.trim()
    }

    fun listFocusApps(): List<Pair<String, Boolean>> {
        val (code, out) = execSu("""[ -x "$CTL" ] && sh "$CTL" list-apps || pm list packages -3 | cut -d: -f2 | tr -d '\r' | sort | sed 's/^/0|/'""")
        if (code != 0 || out.isEmpty()) return emptyList()
        return out.lines().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size == 2 && parts[1].isNotBlank()) parts[1].trim() to (parts[0] == "1") else null
        }.sortedWith(compareByDescending<Pair<String, Boolean>> { it.second }.thenBy { it.first })
    }

    fun toggleFocusApp(pkg: String): Boolean {
        val safe = pkg.replace(Regex("[^a-zA-Z0-9._]"), "")
        if (safe.isEmpty()) return false
        val (_, out) = execSu("""[ -x "$CTL" ] && sh "$CTL" toggle-app "$safe" || echo 0""")
        return out.trim() == "1"
    }
}
