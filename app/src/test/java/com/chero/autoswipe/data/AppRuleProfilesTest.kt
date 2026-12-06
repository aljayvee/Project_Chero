package com.chero.autoswipe.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRuleProfilesTest {

    private val base = CheroSettings(
        adKeywords = listOf("sponsored", "learn more", "shop now"),
        neverSkipKeywords = listOf("@favcreator")
    )

    @Test
    fun `every TikTok variant shares one profile, other apps use their package`() {
        CheroSettings.DEFAULT_TIKTOK_PACKAGES.forEach {
            assertEquals("tiktok", AppRuleProfiles.profileKeyFor(it))
        }
        assertEquals("dramabox", AppRuleProfiles.profileKeyFor("com.storymatrix.drama"))
        assertEquals("com.example.player", AppRuleProfiles.profileKeyFor("com.example.player"))
        assertEquals("", AppRuleProfiles.profileKeyFor(""))
    }

    @Test
    fun `app words are added and muted words are dropped only in that app`() {
        var s = AppRuleProfiles.addWordForApp(base, "tiktok", RuleListKind.AD, "Live Shopping")
        s = s.copy(
            appRuleProfiles = s.appRuleProfiles + ("tiktok" to
                AppRuleProfiles.setMuted(s.appRuleProfiles.getValue("tiktok"), RuleListKind.AD, "shop now", true))
        )

        val inTikTok = AppRuleProfiles.effectiveSettings(s, "com.ss.android.ugc.trill")
        assertEquals(listOf("sponsored", "learn more", "live shopping"), inTikTok.adKeywords)
        // Other lists are untouched
        assertEquals(base.neverSkipKeywords, inTikTok.neverSkipKeywords)

        val elsewhere = AppRuleProfiles.effectiveSettings(s, "com.storymatrix.drama")
        assertEquals(base.adKeywords, elsewhere.adKeywords)
    }

    @Test
    fun `no profile returns the same settings object`() {
        assertSame(base, AppRuleProfiles.effectiveSettings(base, "com.zhiliaoapp.musically"))
    }

    @Test
    fun `adding an all-apps word for an app turns it back on instead of storing it twice`() {
        val muted = base.copy(
            appRuleProfiles = mapOf(
                "tiktok" to AppRuleProfile(muted = mapOf(RuleListKind.AD to listOf("shop now")))
            )
        )
        val s = AppRuleProfiles.addWordForApp(muted, "tiktok", RuleListKind.AD, "  Shop Now ")
        // The profile is now empty, so it is dropped entirely
        assertNull(s.appRuleProfiles["tiktok"])
        assertTrue("shop now" in AppRuleProfiles.effectiveSettings(s, "com.zhiliaoapp.musically").adKeywords)
    }

    @Test
    fun `adding a word unmutes it and removing it leaves an empty profile`() {
        var p = AppRuleProfiles.setMuted(AppRuleProfile(), RuleListKind.READY, "skip", true)
        assertEquals(listOf("skip"), p.mutedWords(RuleListKind.READY))
        p = AppRuleProfiles.addWord(p, RuleListKind.READY, "Skip")
        assertTrue(p.mutedWords(RuleListKind.READY).isEmpty())
        assertEquals(listOf("skip"), p.addedWords(RuleListKind.READY))
        p = AppRuleProfiles.removeWord(p, RuleListKind.READY, "SKIP")
        assertTrue(p.isEmpty())
        assertTrue(AppRuleProfiles.compact(mapOf("tiktok" to p)).isEmpty())
    }

    @Test
    fun `profiles survive an encode and decode round trip, including quotes and Unicode`() {
        val profiles = mapOf(
            "tiktok" to AppRuleProfile(
                added = mapOf(RuleListKind.AD to listOf("quảng cáo", "say \"hi\"")),
                muted = mapOf(RuleListKind.READY to listOf("skip"))
            ),
            "com.example.player" to AppRuleProfile(added = mapOf(RuleListKind.NEVER_SKIP to listOf("@me")))
        )
        assertEquals(profiles, AppRuleProfiles.decode(AppRuleProfiles.encode(profiles)))
        assertTrue(AppRuleProfiles.decode("not json").isEmpty())
        assertTrue(AppRuleProfiles.decode(null).isEmpty())
    }

    @Test
    fun `merging keeps both sides without duplicates`() {
        val mine = mapOf("tiktok" to AppRuleProfile(added = mapOf(RuleListKind.AD to listOf("live"))))
        val theirs = mapOf(
            "tiktok" to AppRuleProfile(
                added = mapOf(RuleListKind.AD to listOf("LIVE", "gift")),
                muted = mapOf(RuleListKind.AD to listOf("sponsored"))
            ),
            "dramabox" to AppRuleProfile(added = mapOf(RuleListKind.EPISODE_END to listOf("next")))
        )
        val merged = AppRuleProfiles.merge(mine, theirs)
        assertEquals(setOf("live", "gift"), merged.getValue("tiktok").addedWords(RuleListKind.AD).toSet())
        assertEquals(listOf("sponsored"), merged.getValue("tiktok").mutedWords(RuleListKind.AD))
        assertEquals(listOf("next"), merged.getValue("dramabox").addedWords(RuleListKind.EPISODE_END))
    }

    @Test
    fun `backups carry app rules, and older backups leave them alone`() {
        val withRules = base.copy(
            appRuleProfiles = mapOf("tiktok" to AppRuleProfile(added = mapOf(RuleListKind.AD to listOf("live"))))
        )
        val json = RulePackSerializer.encode(withRules)
        val payload = RulePackSerializer.decode(json).getOrThrow()
        assertEquals(withRules.appRuleProfiles, payload.appRuleProfiles)

        val replaced = RulePackSerializer.applyImport(CheroSettings(), payload, RuleImportMode.REPLACE)
        assertEquals(withRules.appRuleProfiles, replaced.updatedSettings.appRuleProfiles)

        // A version 2 file has no app rules: restoring it must not wipe the current ones
        val oldFile = """{"app":"ProjectChero","version":2,"adKeywords":["ad"]}"""
        val oldPayload = RulePackSerializer.decode(oldFile).getOrThrow()
        assertNull(oldPayload.appRuleProfiles)
        val restored = RulePackSerializer.applyImport(withRules, oldPayload, RuleImportMode.REPLACE)
        assertEquals(withRules.appRuleProfiles, restored.updatedSettings.appRuleProfiles)
        assertFalse(restored.updatedSettings.adKeywords.contains("sponsored"))
    }

    @Test
    fun `generic JSON writer output parses back to the same values`() {
        val value = mapOf("a" to listOf("x", "y\n\"z\""), "b" to emptyMap<String, Any>(), "c" to 3, "d" to true)
        val parsed = RulePackSerializer.parseJson(RulePackSerializer.toJson(value)) as Map<*, *>
        assertEquals(listOf("x", "y\n\"z\""), parsed["a"])
        assertEquals(emptyMap<String, Any>(), parsed["b"])
        assertEquals(true, parsed["d"])
    }
}
