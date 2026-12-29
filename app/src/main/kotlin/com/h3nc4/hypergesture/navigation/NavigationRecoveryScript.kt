// Copyright (C) 2026  Henrique Almeida <me@h3nc4.com>
//
// This file is part of HyperGesture.
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

package com.h3nc4.hypergesture.navigation

import android.content.Context
import android.provider.Settings

/** The settings recovery maintains; the repair script and the probe are generated from it. */
internal object NavigationSettingTargets {
    val all = listOf(
        SettingTarget("global", "force_fsg_nav_bar", "1"),
        SettingTarget("secure", "navigation_mode", "2"),
    )

    /** Only meaningful, and only written, on HyperOS builds. */
    private val hyperOs = listOf(
        SettingTarget("global", "use_gesture_version_three", "1"),
    )

    fun targets(includeHyperOs: Boolean): List<SettingTarget> = if (includeHyperOs) all + hyperOs else all

    fun verified(values: Map<String, String?>, includeHyperOs: Boolean = false): Boolean {
        if (!all.all { values[it.key] == it.value }) return false
        if (!includeHyperOs) return true
        // A build that does not expose the gesture flag reports null. Treat that as not
        // applicable so a ROM that ignores the write cannot trigger a shell every time.
        val flag = hyperOs.single()
        return values[flag.key]?.let { it == flag.value } ?: true
    }

    fun buttonsHidden(values: Map<String, String?>): Boolean = values["force_fsg_nav_bar"] == "1" || values["navigation_mode"] == "2"
}

internal data class SettingTarget(val namespace: String, val key: String, val value: String)

/** Reading these needs no permission and no process; that is what keeps probes free. */
internal interface SettingsReader {
    fun navigationValues(): Map<String, String?>
}

internal class ContentResolverSettingsReader(private val context: Context) : SettingsReader {
    override fun navigationValues(): Map<String, String?> = mapOf(
        "force_fsg_nav_bar" to Settings.Global.getString(context.contentResolver, "force_fsg_nav_bar"),
        "navigation_mode" to Settings.Secure.getString(context.contentResolver, "navigation_mode"),
        "use_gesture_version_three" to
            Settings.Global.getString(context.contentResolver, "use_gesture_version_three"),
    )
}

/** Builds the repair script from [NavigationSettingTargets], so the two cannot drift. */
internal object NavigationRecoveryScript {

    private val PACKAGE_NAME = Regex("[A-Za-z0-9_.]+")

    /**
     * @param guard reads the settings first and repairs only on a mismatch; forced runs
     * write unconditionally.
     * @param includeExemptions grants the app-ops and battery exemptions; only forced runs
     * need them, and granting them on every probe would defeat the point of the probe.
     *
     * Shizuku's shell runs as user 0, which is the user these settings target, so the
     * commands need no explicit `--user` flag.
     */
    fun build(packageName: String, includeExemptions: Boolean, hyperOs: Boolean, guard: Boolean): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }

        val targets = NavigationSettingTargets.targets(includeHyperOs = hyperOs)
        val repairs = buildList {
            addAll(targets.map { "settings put ${it.namespace} ${it.key} ${it.value}" })
            if (hyperOs) {
                // The overlay rides along with any target mismatch; it cannot be probed
                // without a shell, but it is re-enabled together with the gesture flag.
                add(
                    """
                    if cmd overlay list 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.threebutton'; then
                      cmd overlay disable com.android.internal.systemui.navbar.threebutton 2>/dev/null || true
                    fi
                    """.trimIndent(),
                )
            }
        }
        val body = if (guard) {
            val mismatch = targets.joinToString(" || ") {
                "[ \"\$(settings get ${it.namespace} ${it.key})\" != \"${it.value}\" ]"
            }
            buildString {
                appendLine("if $mismatch; then")
                repairs.forEach { appendLine(it.prependIndent("  ")) }
                appendLine("fi")
            }
        } else {
            repairs.joinToString("\n")
        }
        val exemptions = if (includeExemptions) {
            buildString {
                appendLine("exemption_failed=0")
                listOf(
                    "appops set $packageName 10008 allow 2>/dev/null",
                    "appops set $packageName 10021 allow 2>/dev/null",
                    "appops set $packageName android:get_usage_stats allow 2>/dev/null",
                    "dumpsys deviceidle whitelist +$packageName 2>/dev/null",
                    "am set-standby-bucket $packageName active 2>/dev/null",
                ).forEach { appendLine("$it || exemption_failed=1") }
                // Shizuku keeps itself alive with the same grants, but nothing about them is
                // tracked: a ROM that refuses one must not hold the app's own grants back.
                ShizukuKeepAlive.commands().forEach { appendLine("$it || true") }
                // The grants can fail silently, so success needs a positive marker rather
                // than relying on the exit code alone.
                appendLine("echo \"$EXEMPTIONS_MARKER$((1 - exemption_failed))\"")
                appendLine("exit \$exemption_failed")
            }
        } else {
            ""
        }
        return listOf(body, exemptions).filter { it.isNotBlank() }.joinToString("\n")
    }

    /** True only when the script ran to the end and every grant reported success. */
    fun grantsSucceeded(output: String): Boolean = output.lineSequence().any { it.trim() == "${EXEMPTIONS_MARKER}1" }

    fun buildRestoreButtons(hyperOs: Boolean): String = buildList {
        add("settings put global force_fsg_nav_bar 0")
        add("settings put secure navigation_mode 0")
        if (hyperOs) {
            add(
                """
                if cmd overlay list 2>/dev/null | grep -q '\[ \] com.android.internal.systemui.navbar.threebutton'; then
                  cmd overlay enable com.android.internal.systemui.navbar.threebutton 2>/dev/null || true
                fi
                if cmd overlay list 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.gestural'; then
                  cmd overlay disable com.android.internal.systemui.navbar.gestural 2>/dev/null || true
                fi
                """.trimIndent(),
            )
        }
    }.joinToString("\n")

    /** Undoes the device-wide half of [ShizukuKeepAlive.commands]; see its restoreCommands. */
    fun buildRestoreShizukuKeepAlive(): String = ShizukuKeepAlive.restoreCommands().joinToString("\n")

    /**
     * @param onFailure appended to the writes that matter for setup, so the generated script
     * can count them; the runner's best-effort restores pass nothing.
     */
    fun buildRestoreAccessibilityService(packageName: String, onFailure: String = ""): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }
        val target = accessibilityService(packageName)
        return """
            curr="$(settings get secure enabled_accessibility_services 2>/dev/null)"
            case ":${'$'}curr:" in
              *":$target:"*|*":$packageName/.service.HyperGestureAccessibilityService:"*)
                new_curr="${'$'}curr"
                ;;
              *)
                if [ -z "${'$'}curr" ] || [ "${'$'}curr" = "null" ]; then
                  new_curr="$target"
                else
                  new_curr="${'$'}curr:$target"
                fi
                ;;
            esac
            settings put secure accessibility_enabled 0
            (sleep 0.2 2>/dev/null || sleep 1)
            settings put secure enabled_accessibility_services "${'$'}new_curr"$onFailure
            settings put secure accessibility_enabled 1$onFailure
        """.trimIndent()
    }

    fun buildDisableAccessibilityService(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }
        return buildList {
            add(READ_SERVICES)
            addAll(stripOwnServiceLines(packageName))
            add("settings put secure enabled_accessibility_services \"${'$'}without_self\"")
            add("if [ -z \"${'$'}without_self\" ]; then")
            add("  settings put secure accessibility_enabled 0")
            add("fi")
        }.joinToString("\n")
    }

    /**
     * Every grant the setup checklist needs from Shizuku, in the one order that works.
     *
     * @param restrictedSettingsApply writes `ACCESS_RESTRICTED_SETTINGS` before enabling the
     * service (Android 13+ greys out the Accessibility switch until allowed).
     * @param includeBattery grants the doze and standby exemptions too. HyperOS handles
     * battery by hand, and off HyperOS a grant that already reads back needs no second one,
     * so the caller says when it is wanted.
     * @param includeAccessibility rewrites HyperGesture's entry in the enabled services. Left
     * out when the service is already live: the rewrite drops the entry for the moment
     * between the strip and the re-add, and can end with nothing bound at all.
     */
    fun buildSetupPermissions(
        packageName: String,
        restrictedSettingsApply: Boolean,
        includeBattery: Boolean,
        includeAccessibility: Boolean = true,
    ): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }
        val full = accessibilityService(packageName)
        val short = accessibilityService(packageName, short = true)
        return buildList {
            add("setup_failed=0")
            if (restrictedSettingsApply) {
                // `cmd appops` only exists on newer builds, hence the plain `appops`
                // fallback; either one lifts the greyed-out switch. Non-fatal here so a
                // ROM that blocks shell appops does not abort when the switch is already allowed;
                // callers verify the live service binding afterwards.
                add(
                    "(cmd appops set $packageName ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null || " +
                        "appops set $packageName ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null) || true",
                )
                add("appops write-settings 2>/dev/null || true")
            }
            if (includeAccessibility) {
                // Android caches an AppOps rejection in enabled_accessibility_services until the
                // list itself changes (e2e/device.sh), so an entry that is already there is taken
                // out and given a moment for AccessibilityManagerService to observe the removal
                // before it goes back in.
                add(READ_SERVICES)
                add("case \":${'$'}curr:\" in")
                add("  *\":$full:\"*|*\":$short:\"*)")
                addAll(stripOwnServiceLines(packageName).map { it.prependIndent("    ") })
                add("    settings put secure enabled_accessibility_services \"${'$'}without_self\" || setup_failed=1")
                add("    (sleep 0.5 2>/dev/null || sleep 1)")
                add("    ;;")
                add("esac")
                // The re-add re-reads the list, so it appends to whatever the strip just left.
                addAll(buildRestoreAccessibilityService(packageName, onFailure = " || setup_failed=1").lines())
            }
            if (includeBattery) {
                add("dumpsys deviceidle whitelist +$packageName 2>/dev/null || setup_failed=1")
                add("appops set $packageName RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true")
                add("appops set $packageName RUN_IN_BACKGROUND allow 2>/dev/null || true")
                add("am set-standby-bucket $packageName active 2>/dev/null || true")
            }
            // The grants can fail silently, so success needs a positive marker rather than
            // relying on the exit code alone.
            add("echo \"$SETUP_GRANTS_MARKER${'$'}((1 - setup_failed))\"")
            add("exit ${'$'}setup_failed")
        }.joinToString("\n")
    }

    /** True only when the script ran to the end and every setup grant reported success. */
    fun setupGrantsSucceeded(output: String): Boolean = output.lineSequence().any { it.trim() == "${SETUP_GRANTS_MARKER}1" }

    private fun accessibilityService(packageName: String, short: Boolean = false): String = if (short) {
        "$packageName/.service.HyperGestureAccessibilityService"
    } else {
        "$packageName/$packageName.service.HyperGestureAccessibilityService"
    }

    /** Drops HyperGesture's own entry from `curr`, keeping every other enabled service. */
    private fun stripOwnServiceLines(packageName: String): List<String> {
        val full = accessibilityService(packageName)
        val short = accessibilityService(packageName, short = true)
        return listOf(
            "without_self=\"\"",
            "IFS=':'",
            "for entry in ${'$'}curr; do",
            "  case \"${'$'}entry\" in",
            "    \"\"|\"null\"|\"$full\"|\"$short\") ;;",
            "    *)",
            "      if [ -z \"${'$'}without_self\" ]; then",
            "        without_self=\"${'$'}entry\"",
            "      else",
            "        without_self=\"${'$'}without_self:${'$'}entry\"",
            "      fi",
            "      ;;",
            "  esac",
            "done",
            "unset IFS",
        )
    }

    private const val READ_SERVICES = "curr=\"\$(settings get secure enabled_accessibility_services 2>/dev/null)\""

    private const val EXEMPTIONS_MARKER = "EXEMPTIONS="
    private const val SETUP_GRANTS_MARKER = "SETUP_GRANTS="
}
