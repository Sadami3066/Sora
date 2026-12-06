package io.github.sadami3066.sora.theme

import io.github.sadami3066.sora.design.DdThemeVisualFamily

enum class ThemeAppearanceMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    fun resolveDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun parse(raw: String?): ThemeAppearanceMode = entries.firstOrNull { it.key == raw } ?: SYSTEM
    }
}

sealed interface ThemeChoice {
    val key: String

    data object Pi : ThemeChoice {
        override val key: String = "pi"
    }

    data object Minimal : ThemeChoice {
        override val key: String = "minimal"
    }

    data object Oceanic : ThemeChoice {
        override val key: String = "oceanic"
    }

    data object TokyoNight : ThemeChoice {
        override val key: String = "tokyo-night"
    }

    data class Pack(val pluginId: String, val themeId: String) : ThemeChoice {
        override val key: String = "$PACK_PREFIX$pluginId/$themeId"
    }

    fun visualFamily(): DdThemeVisualFamily = when (this) {
        Pi -> DdThemeVisualFamily.SORA
        Minimal -> DdThemeVisualFamily.MONO
        Oceanic -> DdThemeVisualFamily.OCEAN
        TokyoNight -> DdThemeVisualFamily.VIOLET
        is Pack -> DdThemeVisualFamily.CUSTOM
    }

    companion object {
        const val PACK_PREFIX: String = "pack:"

        val builtIn: List<ThemeChoice> = listOf(
            Minimal,
            Pi,
            Oceanic,
            TokyoNight,
        )

        fun parse(raw: String?): ThemeChoice = fromKey(raw) ?: Minimal

        fun fromKey(raw: String?): ThemeChoice? {
            if (raw.isNullOrBlank()) return null
            return when (raw) {
                Pi.key -> Pi
                Minimal.key -> Minimal
                Oceanic.key, "night-owl" -> Oceanic
                TokyoNight.key, "classic", "classic-blue" -> TokyoNight
                else -> pack(raw)
            }
        }

        fun pack(pluginId: String, themeId: String): Pack? =
            if (isValidPluginId(pluginId) && ThemePackCodec.isValidThemeId(themeId)) {
                Pack(pluginId, themeId)
            } else {
                null
            }

        private fun pack(raw: String): Pack? {
            if (!raw.startsWith(PACK_PREFIX)) return null
            val body = raw.removePrefix(PACK_PREFIX)
            val slash = body.indexOf('/')
            if (slash <= 0 || slash != body.lastIndexOf('/')) return null
            return pack(body.substring(0, slash), body.substring(slash + 1))
        }

        private fun isValidPluginId(value: String): Boolean =
            value.length <= 128 && PLUGIN_ID.matches(value)

        private val PLUGIN_ID = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    }
}
