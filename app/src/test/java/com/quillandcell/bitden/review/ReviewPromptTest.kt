package com.quillandcell.bitden.review

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPromptTest {
    @Test
    fun asksOnlyAfterThreeLongSessionsAndOnlyOnce() {
        assertFalse(ReviewPrompt.isDue(asked = false, sessions = 0))
        assertFalse(ReviewPrompt.isDue(asked = false, sessions = 2))
        assertTrue(ReviewPrompt.isDue(asked = false, sessions = 3))
        assertTrue(ReviewPrompt.isDue(asked = false, sessions = 9))
        assertFalse(ReviewPrompt.isDue(asked = true, sessions = 9))
    }
}
