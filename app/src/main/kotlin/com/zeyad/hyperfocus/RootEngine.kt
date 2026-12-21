package com.zeyad.hyperfocus

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

data class Telemetry(
    val mode: String = "balanced",
    val activeProfile: String = "balanced",
    val fgPkg: String = "",
    val activePkg: String = "",
    val tempDc: Int = 320,
    val p6CurKHz: Int = 0,
    val p6MinKHz: Int = 0,
    val p6MaxKHz: Int = 0,
    val p0CurKHz: Int = 0,
    val p0MaxKHz: Int = 0,
    val gpuCurKHz: Int = 0,
    val gpuMaxKHz: Int = 0,
    val gpuLoad: Int = 0,
    val gpuBoostOn: Boolean = false,
    val uclampMin: String = "10",
    val bgUclampMax: String = "50",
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

    private const val MOD_CTL = "/data/adb/modules/hyperfocus_g100/bin/hyperfocus_ctl.sh"
    private const val STATE_DIR = "/data/adb/hyperfocus_pro"
    private const val CONF_FILE = "$STATE_DIR/config.env"
    private const val APPS_FILE = "$STATE_DIR/focus_apps.list"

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

    private fun initStoreShell(): String = """
        mkdir -p "$STATE_DIR"
        if [ ! -f "$CONF_FILE" ]; then
          cat > "$CONF_FILE" << 'EOFCONF'
MODE=balanced
ACTIVE_PROFILE=balanced
BG_THROTTLE=1
GAME_MODE_API=1
THERMAL_GUARD=1
THERMAL_LIMIT_DC=430
GPU_TURBO_LEVEL=2
EOFCONF
        fi
        [ ! -f "$APPS_FILE" ] && touch "$APPS_FILE"
        . "$CONF_FILE"
    """.trimIndent()

    private fun applyKernelShell(profileExpr: String, targetPkgExpr: String): String = """
        PROF=$profileExpr
        TPKG=$targetPkgExpr
        P6_MIN_HW=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/cpuinfo_min_freq 2>/dev/null | tr -dc '0-9')
        P6_MAX_HW=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/cpuinfo_max_freq 2>/dev/null | tr -dc '0-9')
        P0_MIN_HW=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_min_freq 2>/dev/null | tr -dc '0-9')
        P0_MAX_HW=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_max_freq 2>/dev/null | tr -dc '0-9')
        [ -z "${'$'}P6_MIN_HW" ] && P6_MIN_HW=500000
        [ -z "${'$'}P6_MAX_HW" ] && P6_MAX_HW=2200000
        [ -z "${'$'}P0_MIN_HW" ] && P0_MIN_HW=500000
        [ -z "${'$'}P0_MAX_HW" ] && P0_MAX_HW=2000000

        case "${'$'}PROF" in
          performance|gaming)
            P6_FLOOR=${'$'}(( P6_MAX_HW * 68 / 100 ))
            P0_FLOOR=${'$'}(( P0_MAX_HW * 60 / 100 ))
            echo "${'$'}P6_MAX_HW" > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo "${'$'}P6_FLOOR" > /sys/devices/system/cpu/cpufreq/policy6/scaling_min_freq 2>/dev/null
            echo "${'$'}P0_MAX_HW" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
            echo "${'$'}P0_FLOOR" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null

            echo 75 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null
            echo 100 > /dev/cpuctl/top-app/cpu.uclamp.max 2>/dev/null
            echo 1 > /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null

            if [ "${'$'}BG_THROTTLE" = "1" ]; then
              echo 15 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
              echo 20 > /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null
            else
              echo 55 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
              echo 65 > /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null
            fi

            echo 1 > /sys/module/ged/parameters/ged_boost_enable 2>/dev/null
            echo 1 > /sys/module/ged/parameters/ged_smart_boost 2>/dev/null
            echo 1 > /sys/module/ged/parameters/is_GED_KPI_enabled 2>/dev/null
            echo 1 > /sys/kernel/fpsgo/common/fpsgo_enable 2>/dev/null
            if [ "${'$'}GPU_TURBO_LEVEL" = "2" ]; then
              echo 1 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
              echo 1 > /sys/module/ged/parameters/gpu_dvfs_enable 2>/dev/null
              echo 0 > /proc/gpufreqv2/fix_target_opp_index 2>/dev/null
            else
              echo 0 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
              echo -1 > /proc/gpufreqv2/fix_target_opp_index 2>/dev/null
            fi

            if [ -n "${'$'}TPKG" ] && [ "${'$'}TPKG" != "com.zeyad.hyperfocus" ]; then
              PID=${'$'}(pidof "${'$'}TPKG" 2>/dev/null | awk '{print ${'$'}1}')
              [ -n "${'$'}PID" ] && renice -n -10 -p "${'$'}PID" >/dev/null 2>&1
              if [ "${'$'}GAME_MODE_API" = "1" ]; then
                cmd game mode performance "${'$'}TPKG" >/dev/null 2>&1
              fi
            fi
            ;;

          powersave|thermal_cool)
            P6_CAP=${'$'}(( P6_MAX_HW * 72 / 100 ))
            P0_CAP=${'$'}(( P0_MAX_HW * 75 / 100 ))
            echo "${'$'}P6_MIN_HW" > /sys/devices/system/cpu/cpufreq/policy6/scaling_min_freq 2>/dev/null
            echo "${'$'}P6_CAP" > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo "${'$'}P0_MIN_HW" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null
            echo "${'$'}P0_CAP" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null

            echo 0 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null
            echo 70 > /dev/cpuctl/top-app/cpu.uclamp.max 2>/dev/null
            echo 0 > /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null
            echo 30 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null

            echo 0 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
            echo 0 > /sys/module/ged/parameters/ged_boost_enable 2>/dev/null
            echo -1 > /proc/gpufreqv2/fix_target_opp_index 2>/dev/null
            ;;

          *)
            # balanced
            echo "${'$'}P6_MAX_HW" > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo "${'$'}P6_MIN_HW" > /sys/devices/system/cpu/cpufreq/policy6/scaling_min_freq 2>/dev/null
            echo "${'$'}P0_MAX_HW" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
            echo "${'$'}P0_MIN_HW" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null

            echo 10 > /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null
            echo 100 > /dev/cpuctl/top-app/cpu.uclamp.max 2>/dev/null
            echo 0 > /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null

            if [ "${'$'}BG_THROTTLE" = "1" ]; then
              echo 40 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
            else
              echo 70 > /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null
            fi

            echo 0 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
            echo 1 > /sys/module/ged/parameters/ged_smart_boost 2>/dev/null
            echo -1 > /proc/gpufreqv2/fix_target_opp_index 2>/dev/null
            ;;
        esac

        sed -i "s/^ACTIVE_PROFILE=.*/ACTIVE_PROFILE=${'$'}PROF/" "$CONF_FILE" 2>/dev/null
    """.trimIndent()

    fun fetchTelemetry(): Telemetry {
        val (code, out) = execSu(
            """
            ${initStoreShell()}
            MOD=0
            [ -x "$MOD_CTL" ] && MOD=1
            T=${'$'}(cat /sys/class/power_supply/battery/temp 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}T" ] && T=320
            P6C=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_cur_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P6C" ] && P6C=0
            P6MIN=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_min_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P6MIN" ] && P6MIN=0
            P6M=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/cpuinfo_max_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P6M" ] && P6M=0
            P0C=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P0C" ] && P0C=0
            P0M=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_max_freq 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}P0M" ] && P0M=0
            GL=${'$'}(cat /sys/module/ged/parameters/gpu_loading 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}GL" ] && GL=0
            GB=${'$'}(cat /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}GB" ] && GB=0
            GPUC=${'$'}(grep -iE 'cur_freq|freq:' /proc/gpufreqv2/gpufreq_status 2>/dev/null | head -n1 | grep -oE '[0-9]{5,7}' | head -n1); [ -z "${'$'}GPUC" ] && GPUC=0
            GPUM=${'$'}(head -n3 /proc/gpufreqv2/gpu_working_opp_table 2>/dev/null | grep -oE 'freq:[[:space:]]*[0-9]+' | head -n1 | tr -dc '0-9'); [ -z "${'$'}GPUM" ] && GPUM=0
            UC=${'$'}(cat /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null | tr -d '\n\r ')
            BGMAX=${'$'}(cat /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null | tr -d '\n\r ')
            FG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | sed -n 's/.* \([a-zA-Z0-9._]*\)\/.*/\1/p')
            DM=0
            pgrep -f hyperfocus_daemon >/dev/null 2>&1 && DM=1
            printf '{"mod":%s,"mode":"%s","active_profile":"%s","fg_pkg":"%s","temp_dc":%s,"p6_cur":%s,"p6_min":%s,"p6_max":%s,"p0_cur":%s,"p0_max":%s,"gpu_cur":%s,"gpu_max":%s,"gpu_load":%s,"gpu_boost":%s,"uclamp_min":"%s","bg_max":"%s","bg_throttle":%s,"game_mode":%s,"thermal_guard":%s,"thermal_limit":%s,"gpu_level":%s,"daemon":%s}\n' \
              "${'$'}MOD" "${'$'}MODE" "${'$'}ACTIVE_PROFILE" "${'$'}FG" "${'$'}T" "${'$'}P6C" "${'$'}P6MIN" "${'$'}P6M" "${'$'}P0C" "${'$'}P0M" "${'$'}GPUC" "${'$'}GPUM" "${'$'}GL" "${'$'}GB" "${'$'}UC" "${'$'}BGMAX" "${'$'}BG_THROTTLE" "${'$'}GAME_MODE_API" "${'$'}THERMAL_GUARD" "${'$'}THERMAL_LIMIT_DC" "${'$'}GPU_TURBO_LEVEL" "${'$'}DM"
            """.trimIndent()
        )
        if (code != 0 || out.isEmpty()) return Telemetry(rootGranted = false)
        val jsonLine = out.lines().lastOrNull { it.trim().startsWith("{") } ?: return Telemetry(rootGranted = true)
        return try {
            val j = JSONObject(jsonLine)
            Telemetry(
                mode = j.optString("mode", "balanced"),
                activeProfile = j.optString("active_profile", "balanced"),
                fgPkg = j.optString("fg_pkg", ""),
                activePkg = j.optString("fg_pkg", ""),
                tempDc = j.optInt("temp_dc", 320),
                p6CurKHz = j.optInt("p6_cur", 0),
                p6MinKHz = j.optInt("p6_min", 0),
                p6MaxKHz = j.optInt("p6_max", 0),
                p0CurKHz = j.optInt("p0_cur", 0),
                p0MaxKHz = j.optInt("p0_max", 0),
                gpuCurKHz = j.optInt("gpu_cur", 0),
                gpuMaxKHz = j.optInt("gpu_max", 0),
                gpuLoad = j.optInt("gpu_load", 0),
                gpuBoostOn = j.optInt("gpu_boost", 0) == 1,
                uclampMin = formatClamp(j.optString("uclamp_min", "10")),
                bgUclampMax = formatClamp(j.optString("bg_max", "50")),
                bgThrottle = j.optInt("bg_throttle", 1) == 1,
                gameMode = j.optInt("game_mode", 1) == 1,
                thermalGuard = j.optInt("thermal_guard", 1) == 1,
                thermalLimitDc = j.optInt("thermal_limit", 430),
                gpuLevel = j.optInt("gpu_level", 2),
                daemonRunning = j.optInt("daemon", 0) == 1 || EdgeOverlayService.isRunning,
                rootGranted = true,
                moduleInstalled = j.optInt("mod", 0) == 1
            )
        } catch (_: Throwable) {
            Telemetry(rootGranted = true)
        }
    }

    private fun formatClamp(raw: String): String {
        val v = raw.trim()
        return when {
            v.equals("max", ignoreCase = true) -> "100%"
            v.isEmpty() -> "--"
            else -> {
                val n = v.toDoubleOrNull()
                if (n != null) "${n.toInt()}%" else v
            }
        }
    }

    fun setMode(mode: String) {
        val safeMode = when (mode) {
            "auto", "performance", "balanced", "powersave" -> mode
            else -> "balanced"
        }
        execSu(
            """
            ${initStoreShell()}
            sed -i "s/^MODE=.*/MODE=$safeMode/" "$CONF_FILE"
            . "$CONF_FILE"
            [ -x "$MOD_CTL" ] && sh "$MOD_CTL" set-mode "$safeMode" >/dev/null 2>&1
            FG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | sed -n 's/.* \([a-zA-Z0-9._]*\)\/.*/\1/p')
            TARGET_PROF="$safeMode"
            if [ "$safeMode" = "auto" ]; then
              if [ -n "${'$'}FG" ] && grep -qx "${'$'}FG" "$APPS_FILE" 2>/dev/null; then
                TARGET_PROF="gaming"
              else
                TARGET_PROF="balanced"
              fi
            fi
            ${applyKernelShell("\"\$TARGET_PROF\"", "\"\$FG\"")}
            """.trimIndent()
        )
    }

    fun setOption(key: String, value: String) {
        val allowed = setOf("BG_THROTTLE", "GAME_MODE_API", "THERMAL_GUARD", "THERMAL_LIMIT_DC", "GPU_TURBO_LEVEL")
        if (key !in allowed) return
        val safeVal = value.replace(Regex("[^0-9]"), "")
        if (safeVal.isEmpty()) return
        execSu(
            """
            ${initStoreShell()}
            if grep -q "^$key=" "$CONF_FILE"; then
              sed -i "s/^$key=.*/$key=$safeVal/" "$CONF_FILE"
            else
              echo "$key=$safeVal" >> "$CONF_FILE"
            fi
            . "$CONF_FILE"
            [ -x "$MOD_CTL" ] && sh "$MOD_CTL" set-opt "$key" "$safeVal" >/dev/null 2>&1
            FG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | sed -n 's/.* \([a-zA-Z0-9._]*\)\/.*/\1/p')
            ${applyKernelShell("\"\$ACTIVE_PROFILE\"", "\"\$FG\"")}
            """.trimIndent()
        )
    }

    fun evaluateAutoAndThermalTick() {
        execSu(
            """
            ${initStoreShell()}
            T=${'$'}(cat /sys/class/power_supply/battery/temp 2>/dev/null | tr -dc '0-9'); [ -z "${'$'}T" ] && T=320
            FG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | sed -n 's/.* \([a-zA-Z0-9._]*\)\/.*/\1/p')

            if [ "${'$'}THERMAL_GUARD" = "1" ] && [ "${'$'}T" -ge "${'$'}THERMAL_LIMIT_DC" ]; then
              if [ "${'$'}ACTIVE_PROFILE" != "thermal_cool" ]; then
                ${applyKernelShell("\"thermal_cool\"", "\"\$FG\"")}
              fi
              exit 0
            fi

            if [ "${'$'}MODE" = "auto" ]; then
              if [ -n "${'$'}FG" ] && grep -qx "${'$'}FG" "$APPS_FILE" 2>/dev/null; then
                WANT="gaming"
              else
                WANT="balanced"
              fi
              if [ "${'$'}ACTIVE_PROFILE" != "${'$'}WANT" ]; then
                ${applyKernelShell("\"\$WANT\"", "\"\$FG\"")}
              fi
            elif [ "${'$'}ACTIVE_PROFILE" = "thermal_cool" ] && [ "${'$'}T" -le ${'$'}(( THERMAL_LIMIT_DC - 20 )) ]; then
              ${applyKernelShell("\"\$MODE\"", "\"\$FG\"")}
            fi
            """.trimIndent()
        )
    }

    fun boostCurrentForegroundNow(): String {
        val (_, out) = execSu(
            """
            ${initStoreShell()}
            FG=${'$'}(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity=|mResumedActivity:' | sed -n 's/.* \([a-zA-Z0-9._]*\)\/.*/\1/p')
            sed -i "s/^MODE=.*/MODE=performance/" "$CONF_FILE"
            . "$CONF_FILE"
            [ -x "$MOD_CTL" ] && sh "$MOD_CTL" apply gaming "${'$'}FG" >/dev/null 2>&1
            ${applyKernelShell("\"gaming\"", "\"\$FG\"")}
            if [ -n "${'$'}FG" ] && [ "${'$'}FG" != "com.zeyad.hyperfocus" ]; then
              echo "${'$'}FG"
            else
              echo ""
            fi
            """.trimIndent()
        )
        return out.lines().lastOrNull()?.trim() ?: ""
    }

    fun listFocusApps(): List<Pair<String, Boolean>> {
        val (code, out) = execSu(
            """
            ${initStoreShell()}
            pm list packages -3 | cut -d: -f2 | tr -d '\r' | sort | while read -r P; do
              [ -z "${'$'}P" ] && continue
              [ "${'$'}P" = "com.zeyad.hyperfocus" ] && continue
              if grep -qx "${'$'}P" "$APPS_FILE" 2>/dev/null; then
                echo "1|${'$'}P"
              else
                echo "0|${'$'}P"
              fi
            done
            """.trimIndent()
        )
        if (code != 0 || out.isEmpty()) return emptyList()
        return out.lines().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size == 2 && parts[1].isNotBlank()) parts[1].trim() to (parts[0] == "1") else null
        }.sortedWith(compareByDescending<Pair<String, Boolean>> { it.second }.thenBy { it.first })
    }

    fun toggleFocusApp(pkg: String): Boolean {
        val safe = pkg.replace(Regex("[^a-zA-Z0-9._]"), "")
        if (safe.isEmpty()) return false
        val (_, out) = execSu(
            """
            ${initStoreShell()}
            [ -x "$MOD_CTL" ] && sh "$MOD_CTL" toggle-app "$safe" >/dev/null 2>&1
            if grep -qx "$safe" "$APPS_FILE" 2>/dev/null; then
              grep -vx "$safe" "$APPS_FILE" > "${APPS_FILE}.tmp" && mv "${APPS_FILE}.tmp" "$APPS_FILE"
              echo 0
            else
              echo "$safe" >> "$APPS_FILE"
              echo 1
            fi
            """.trimIndent()
        )
        return out.lines().lastOrNull()?.trim() == "1"
    }
}
