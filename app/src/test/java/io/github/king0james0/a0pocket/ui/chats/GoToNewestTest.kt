package io.github.king0james0.a0pocket.ui.chats

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B1: the "go to the newest message" button shows only while the last row of the list is off screen. */
class GoToNewestTest {
    @Test
    fun showsWhenTheLastRowIsOffScreen() {
        assertTrue(showGoToNewest(lastVisible = 12, total = 40))
        assertTrue(showGoToNewest(lastVisible = 38, total = 40))
    }

    @Test
    fun hidesAtTheLastRow() {                                       // CONTROL: at the bottom, no button
        assertFalse(showGoToNewest(lastVisible = 39, total = 40))
        assertFalse(showGoToNewest(lastVisible = 0, total = 1))
    }

    @Test
    fun hidesWithNoRows() {
        assertFalse(showGoToNewest(lastVisible = null, total = 0))
    }
}
