package com.kodbot.companion

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    @Test
    fun `theme storage round trips and unknown values fall back to system`() {
        assertEquals(AppTheme.SYSTEM, appThemeFromStorage(null))
        assertEquals(AppTheme.SYSTEM, appThemeFromStorage("nonsense"))
        assertEquals(AppTheme.DARK, appThemeFromStorage("dark"))
        assertEquals(AppTheme.LIGHT, appThemeFromStorage("light"))
        for (theme in AppTheme.entries) {
            assertEquals(theme, appThemeFromStorage(appThemeStorageValue(theme)))
        }
    }

    @Test
    fun `parses about payload with speech status`() {
        val about = parseAbout(
            JSONObject(
                """
                {"app":"kodbot","version":"0.1.70","node":"v24.0.0","platform":"linux","arch":"x64",
                 "speech":{"stt":"faster-whisper (small, int8)","sttInstalled":true,"tts":"local",
                           "ttsReady":false,"voice":"bg_BG","language":"bg"}}
                """.trimIndent(),
            ),
        )
        assertEquals("kodbot", about.app)
        assertEquals("0.1.70", about.version)
        assertEquals("v24.0.0", about.node)
        assertEquals("linux", about.platform)
        assertTrue(about.speech.sttInstalled)
        assertEquals("bg_BG", about.speech.voice)
        assertEquals("bg", about.speech.language)

        val empty = parseAbout(JSONObject())
        assertEquals("?", empty.version)
        assertEquals("auto", empty.speech.language)
    }

    @Test
    fun `parses usage caps with and without a selected bot`() {
        val appOnly = parseUsageCaps(
            JSONObject(
                """
                {"botToday":null,"appMonth":{"tokens":12400,"costUsd":0.18,"turns":4},
                 "botCaps":null,"appCaps":{"monthlyTokenCap":5000000,"monthlyCostCapUsd":25}}
                """.trimIndent(),
            ),
        )
        assertNull(appOnly.botToday)
        assertNull(appOnly.botCaps)
        assertEquals(12400L, appOnly.appMonth.tokens)
        assertEquals(0.18, appOnly.appMonth.costUsd, 0.0001)
        assertEquals(4, appOnly.appMonth.turns)
        assertEquals(5_000_000L, appOnly.appCaps.monthlyTokenCap)
        assertEquals(25.0, appOnly.appCaps.monthlyCostCapUsd, 0.0001)

        val withBot = parseUsageCaps(
            JSONObject(
                """
                {"botToday":{"tokens":900,"costUsd":0.02,"turns":1},
                 "appMonth":{"tokens":12400,"costUsd":0.18,"turns":4},
                 "botCaps":{"dailyTokenCap":100000,"dailyCostCapUsd":2.5},
                 "appCaps":{"monthlyTokenCap":0,"monthlyCostCapUsd":0}}
                """.trimIndent(),
            ),
        )
        assertEquals(900L, withBot.botToday?.tokens)
        assertEquals(100_000L, withBot.botCaps?.dailyTokenCap)
        assertEquals(2.5, withBot.botCaps?.dailyCostCapUsd ?: 0.0, 0.0001)
        assertEquals(0L, withBot.appCaps.monthlyTokenCap)
    }

    @Test
    fun `formats token counts, dollar amounts and cap fractions`() {
        assertEquals("0", formatTokenCount(0))
        assertEquals("999", formatTokenCount(999))
        assertEquals("1k", formatTokenCount(1_000))
        assertEquals("12.4k", formatTokenCount(12_400))
        assertEquals("150k", formatTokenCount(150_000))
        assertEquals("1M", formatTokenCount(1_000_000))
        assertEquals("2.5M", formatTokenCount(2_500_000))
        assertEquals("$0.00", formatUsd(0.0))
        assertEquals("$0.18", formatUsd(0.18))
        assertEquals("$0.0032", formatUsd(0.0032))
        assertEquals("$12.50", formatUsd(12.5))
        assertEquals(0.5f, capFraction(50L, 100L))
        assertEquals(1f, capFraction(150L, 100L))
        assertNull(capFraction(10L, 0L))
        assertEquals(0.25f, capFraction(5.0, 20.0))
        assertNull(capFraction(5.0, 0.0))
    }

    @Test
    fun `searches settings across English and Bulgarian labels`() {
        assertTrue(searchSettings("   ").isEmpty())
        val theme = searchSettings("theme")
        assertTrue(theme.any { it.page == SettingsPage.PREFERENCES && it.id == "theme" })
        val bulgarian = searchSettings("тъмна", AppLanguage.BG)
        assertTrue(bulgarian.any { it.id == "theme" })
        val usage = searchSettings("monthly limits")
        assertTrue(usage.any { it.page == SettingsPage.USAGE && it.id == "monthly" })
        val voice = searchSettings("микрофон", AppLanguage.BG)
        assertTrue(voice.any { it.page == SettingsPage.VOICE })
        val developer = searchSettings("developer")
        assertTrue(developer.any { it.page == SettingsPage.PREFERENCES && it.id == "developer" })
        val terminal = searchSettings("терминал", AppLanguage.BG)
        assertTrue(terminal.any { it.id == "developer" })
        assertTrue(searchSettings("zzzz-no-match").isEmpty())
    }

    @Test
    fun `settings catalog keys and dynamic labels are translated`() {
        for (entry in SETTINGS_SEARCH_ENTRIES) {
            for (key in listOf(entry.titleKey, entry.subtitleKey, entry.sectionKey)) {
                assertTrue("missing Bulgarian copy for catalog key: $key", AppStrings.hasTranslation(key))
            }
        }
        assertEquals("Вкл. · 2 модела", AppStrings.t(AppLanguage.BG, "On · 2 models"))
        assertEquals("Вкл. · 1 модел", AppStrings.t(AppLanguage.BG, "On · 1 models"))
        assertEquals("2 задачи", AppStrings.t(AppLanguage.BG, "2 tasks"))
        assertEquals("2 от 3 готови", AppStrings.t(AppLanguage.BG, "2 of 3 ready"))
        assertEquals("2 екипни книги", AppStrings.t(AppLanguage.BG, "2 team books"))
    }
}
