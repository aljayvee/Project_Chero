package com.chero.autoswipe.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RulePackAndSerializerTest {

    @Test
    fun `all 6 regional language packs merge cleanly without duplicates and preserve custom rules`() {
        assertEquals(6, RegionalRulePacks.allPacks.size)
        var settings = CheroSettings(
            instantAdBadges = listOf("my custom badge") + CheroSettings.DEFAULT_INSTANT_AD_BADGES
        )

        for (pack in RegionalRulePacks.allPacks) {
            val firstMerge = RegionalRulePacks.mergeInto(settings, pack)
            assertTrue("Expected ${pack.name} to add words", firstMerge.newlyAddedCount > 0)
            settings = firstMerge.updatedSettings

            // Re-merging the same pack adds 0 duplicates
            val secondMerge = RegionalRulePacks.mergeInto(settings, pack)
            assertEquals(0, secondMerge.newlyAddedCount)
        }

        assertTrue(settings.instantAdBadges.contains("my custom badge"))
        assertTrue(settings.instantAdBadges.contains("naka-sponsor"))
        assertTrue(settings.instantAdBadges.contains("广告"))
        assertTrue(settings.skipButtonKeywords.contains("ข้ามโฆษณา"))
        assertTrue(settings.readyKeywords.contains("vuốt lên để tiếp tục"))
    }

    @Test
    fun `JSON export and import round-trips all 5 keyword lists including Unicode and quotes`() {
        val original = CheroSettings(
            skipButtonKeywords = listOf("skip ad", "跳过广告", "id:custom_\"btn\""),
            instantAdBadges = listOf("sponsored", "quảng cáo"),
            readyKeywords = listOf("swipe up", "ปัดขึ้น"),
            adKeywords = listOf("patalastas", "más información"),
            neverSkipKeywords = listOf("@mycdrama", "secret marriage ep 1")
        )

        val json = RulePackSerializer.encode(original)
        val decoded = RulePackSerializer.decode(json).getOrThrow()

        assertEquals(original.skipButtonKeywords, decoded.skipButtonKeywords)
        assertEquals(original.instantAdBadges, decoded.instantAdBadges)
        assertEquals(original.readyKeywords, decoded.readyKeywords)
        assertEquals(original.adKeywords, decoded.adKeywords)
        assertEquals(original.neverSkipKeywords, decoded.neverSkipKeywords)
    }

    @Test
    fun `import supports both MERGE and REPLACE modes and rejects malformed JSON`() {
        val current = CheroSettings(
            skipButtonKeywords = listOf("existing_skip"),
            instantAdBadges = listOf("existing_badge"),
            readyKeywords = listOf("existing_ready"),
            adKeywords = listOf("existing_ad"),
            neverSkipKeywords = listOf("existing_shield")
        )
        val incoming = RulePackPayload(
            skipButtonKeywords = listOf("new_skip", "existing_skip"),
            instantAdBadges = listOf("new_badge"),
            readyKeywords = listOf("new_ready"),
            adKeywords = listOf("new_ad"),
            neverSkipKeywords = listOf("new_shield")
        )

        val merged = RulePackSerializer.applyImport(current, incoming, RuleImportMode.MERGE)
        assertEquals(5, merged.appliedCount)
        assertTrue(merged.updatedSettings.skipButtonKeywords.containsAll(listOf("existing_skip", "new_skip")))
        assertTrue(merged.updatedSettings.neverSkipKeywords.containsAll(listOf("existing_shield", "new_shield")))

        val replaced = RulePackSerializer.applyImport(current, incoming, RuleImportMode.REPLACE)
        assertEquals(listOf("new_badge"), replaced.updatedSettings.instantAdBadges)
        assertEquals(listOf("new_shield"), replaced.updatedSettings.neverSkipKeywords)

        assertTrue(RulePackSerializer.decode("").isFailure)
        assertTrue(RulePackSerializer.decode("not valid json").isFailure)
        assertTrue(RulePackSerializer.decode("""{"unrelated": 123}""").isFailure)
    }
}
