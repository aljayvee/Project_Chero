package com.chero.autoswipe.engine

import com.chero.autoswipe.data.CapturedTextItem
import com.chero.autoswipe.data.CheroSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeverSkipSuggestionsTest {

    private val settings = CheroSettings()

    private fun item(text: String, clickable: Boolean = false) =
        CapturedTextItem(text = text, source = "Accessibility", capturedAtMs = 0L, isClickable = clickable)

    @Test
    fun `prefers the creator handle then series hashtags then other text`() {
        val items = listOf(
            item("The CEO's Hidden Bride EP 12"),
            item("#hiddenbride"),
            item("@moonlight.dramas", clickable = true)
        )
        assertEquals(
            listOf("@moonlight.dramas", "#hiddenbride", "The CEO's Hidden Bride EP 12"),
            NeverSkipSuggestions.suggest(items, settings)
        )
    }

    @Test
    fun `never suggests app buttons, counters, timers or generic tags`() {
        val items = listOf(
            item("Like"),
            item("Like 12.3K"),
            item("1,204 comments"),
            item("Share"),
            item("Follow", clickable = true),
            item("Read or add comments. 12 comments", clickable = true),
            item("For You"),
            item("00:12"),
            item("15s"),
            item("#fyp"),
            item("#cdrama"),
            item("original sound"),
            item("Ok")
        )
        assertTrue(NeverSkipSuggestions.suggest(items, settings).isEmpty())
    }

    @Test
    fun `never suggests text Chero already treats as ad text`() {
        val items = listOf(
            item("Sponsored"),
            item("Shop now and save 50%"),
            item("Swipe up to continue"),
            item("Watch ad to unlock next episode"),
            item("Next episode")
        )
        assertTrue(NeverSkipSuggestions.suggest(items, settings).isEmpty())
    }

    @Test
    fun `short ad words only block whole words, not words that contain them`() {
        // "ad" is an instant ad badge, but "Shadow Queen" must still be a valid suggestion
        val suggestions = NeverSkipSuggestions.suggest(listOf(item("Shadow Queen")), settings)
        assertEquals(listOf("Shadow Queen"), suggestions)
    }

    @Test
    fun `skips duplicates and words that are already protected, and caps the list`() {
        val protectedSettings = settings.copy(neverSkipKeywords = listOf("@moonlight.dramas"))
        val items = listOf(
            item("@moonlight.dramas"),
            item("Hidden Bride"),
            item("hidden bride"),
            item("Moon Palace"),
            item("Royal Vows"),
            item("Jade Throne")
        )
        assertEquals(
            listOf("Hidden Bride", "Moon Palace", "Royal Vows"),
            NeverSkipSuggestions.suggest(items, protectedSettings)
        )
    }

    @Test
    fun `rejects very long captions`() {
        val caption = "This drama is so good you will not believe what happens when she finally finds out the truth"
        assertTrue(NeverSkipSuggestions.suggest(listOf(item(caption)), settings).isEmpty())
    }
}
