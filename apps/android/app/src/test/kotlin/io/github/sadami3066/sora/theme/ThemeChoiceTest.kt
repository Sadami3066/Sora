package io.github.sadami3066.sora.theme

import io.github.sadami3066.sora.design.DdTheme
import io.github.sadami3066.sora.design.DdThemeVisualFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeChoiceTest {
    @Test
    fun parsesBuiltInChoicesAndMigratesLegacy() {
        assertEquals(ThemeChoice.Pi, ThemeChoice.parse("pi"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("system"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("minimal"))
        assertEquals(ThemeChoice.Oceanic, ThemeChoice.parse("oceanic"))
        assertEquals(ThemeChoice.TokyoNight, ThemeChoice.parse("tokyo-night"))

        // Legacy preset migration & removed uncustomized preset fallback
        assertEquals(ThemeChoice.TokyoNight, ThemeChoice.parse("classic"))
        assertEquals(ThemeChoice.TokyoNight, ThemeChoice.parse("classic-blue"))
        assertEquals(ThemeChoice.Oceanic, ThemeChoice.parse("night-owl"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("catppuccin"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("nord"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("rose-pine"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("gruvbox"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("dracula"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("solarized"))
    }

    @Test
    fun visualFamilyMapsAllChoices() {
        assertEquals(DdThemeVisualFamily.SORA, ThemeChoice.Pi.visualFamily())
        assertEquals(DdThemeVisualFamily.MONO, ThemeChoice.Minimal.visualFamily())
        assertEquals(DdThemeVisualFamily.OCEAN, ThemeChoice.Oceanic.visualFamily())
        assertEquals(DdThemeVisualFamily.VIOLET, ThemeChoice.TokyoNight.visualFamily())
        assertEquals(DdThemeVisualFamily.CUSTOM, ThemeChoice.Pack("com.example.plugin", "aurora").visualFamily())
    }

    @Test
    fun parsesAppearanceModesAndResolvesDark() {
        assertEquals(ThemeAppearanceMode.SYSTEM, ThemeAppearanceMode.parse(null))
        assertEquals(ThemeAppearanceMode.SYSTEM, ThemeAppearanceMode.parse("unknown"))
        assertEquals(ThemeAppearanceMode.LIGHT, ThemeAppearanceMode.parse("light"))
        assertEquals(ThemeAppearanceMode.DARK, ThemeAppearanceMode.parse("dark"))
        assertEquals(true, ThemeAppearanceMode.SYSTEM.resolveDark(true))
        assertEquals(false, ThemeAppearanceMode.SYSTEM.resolveDark(false))
        assertEquals(false, ThemeAppearanceMode.LIGHT.resolveDark(true))
        assertEquals(true, ThemeAppearanceMode.DARK.resolveDark(false))
    }

    @Test
    fun parsesPackChoice() {
        val choice = ThemeChoice.parse("pack:com.example.plugin/aurora")
        assertEquals(ThemeChoice.Pack("com.example.plugin", "aurora"), choice)
        assertEquals("pack:com.example.plugin/aurora", choice.key)
    }

    @Test
    fun invalidValuesFallBackToMinimal() {
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse(null))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse(""))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("unknown"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("pack:missing"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("pack:com.example.plugin/"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("pack:com.example.plugin/a/b"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("pack:Com.Example/Aurora"))
        assertEquals(ThemeChoice.Minimal, ThemeChoice.parse("pack:plain/aurora"))
    }

    @Test
    fun packFactoryValidatesIds() {
        assertEquals(ThemeChoice.Pack("com.example.plugin", "aurora"), ThemeChoice.pack("com.example.plugin", "aurora"))
        assertNull(ThemeChoice.pack("com.example.plugin", "Aurora"))
        assertNull(ThemeChoice.pack("com.example.plugin", ""))
        assertNull(ThemeChoice.pack("plugin", "aurora"))
    }

    @Test
    fun builtInChoicesIncludeAllFourCuratedThemesAndExcludeFollowSystem() {
        assertEquals(
            listOf(
                ThemeChoice.Minimal,
                ThemeChoice.Pi,
                ThemeChoice.Oceanic,
                ThemeChoice.TokyoNight,
            ),
            ThemeChoice.builtIn,
        )
        assertEquals(null, ThemeChoice.fromKey("system"))
    }

    @Test
    fun keyRoundTrips() {
        ThemeChoice.builtIn.forEach { choice ->
            assertEquals(choice, ThemeChoice.fromKey(choice.key))
        }
        val pack = ThemeChoice.Pack("com.example.plugin", "aurora")
        assertEquals(pack, ThemeChoice.fromKey(pack.key))
    }

    @Test
    fun paletteCodecRoundTripsAllBuiltInThemesAndLegacy25ColorStrings() {
        ThemeChoice.builtIn.forEach { choice ->
            val light = ThemePalettes.of(choice, dark = false)
            val dark = ThemePalettes.of(choice, dark = true)
            assertEquals(light, ThemePaletteCodec.decode(ThemePaletteCodec.encode(light)))
            assertEquals(dark, ThemePaletteCodec.decode(ThemePaletteCodec.encode(dark)))
        }
        // Backward compatibility with legacy 25-color encoded plugin cache strings
        val legacyEncoded = ThemePaletteCodec.encode(DdTheme.lightClassicBlue())
            .let { full ->
                val prefix = full.substringBefore(';')
                val first25 = full.substringAfter(';').split(',').take(25).joinToString(",")
                "$prefix;$first25"
            }
        assertEquals(DdTheme.lightClassicBlue(), ThemePaletteCodec.decode(legacyEncoded))
        assertNull(ThemePaletteCodec.decode(null))
        assertNull(ThemePaletteCodec.decode("nonsense"))
    }
}
