package io.github.sadami3066.sora.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import io.github.sadami3066.sora.ui.common.BotAvatarPresets

internal object AppIconController {
    fun applyIcon(context: Context, presetId: String) {
        val appContext = context.applicationContext
        val normalizedId = BotAvatarPresets.normalizeSoraPresetId(presetId)
        val pm = appContext.packageManager
        val pkg = appContext.packageName
        val targetAlias = BotAvatarPresets.ALL.firstOrNull { it.id == normalizedId }?.launcherAlias
            ?: BotAvatarPresets.ALL.first().launcherAlias

        val components = BotAvatarPresets.ALL.map { preset ->
            preset.launcherAlias to ComponentName(pkg, "$pkg.${preset.launcherAlias}")
        }

        // Idempotent check: skip PackageManager writes when the active launcher alias already matches.
        val alreadyMatches = components.all { (alias, comp) ->
            val state = runCatching { pm.getComponentEnabledSetting(comp) }
                .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            if (alias == targetAlias) {
                state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                    (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                        alias == BotAvatarPresets.ALL.first().launcherAlias)
            } else {
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                    (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                        alias != BotAvatarPresets.ALL.first().launcherAlias)
            }
        }
        if (alreadyMatches) return

        // Enable the target alias BEFORE disabling others so the system always keeps at least one launcher entry.
        val targetComp = components.first { it.first == targetAlias }.second
        runCatching {
            pm.setComponentEnabledSetting(
                targetComp,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        for ((alias, comp) in components) {
            if (alias == targetAlias) continue
            val currentState = runCatching { pm.getComponentEnabledSetting(comp) }
                .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            if (currentState != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                runCatching {
                    pm.setComponentEnabledSetting(
                        comp,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
        }
    }
}
