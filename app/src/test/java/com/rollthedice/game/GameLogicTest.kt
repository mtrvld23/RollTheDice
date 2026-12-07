package com.rollthedice.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameLogicTest {

    @Test
    fun ranksFollowRoundNumbers() {
        assertEquals("novice", Ranks.forRolls(0).key)
        assertEquals("amateur", Ranks.forRolls(10).key)
        assertEquals("master", Ranks.forRolls(120).key)
        assertEquals(250, Ranks.next(120)?.threshold)
        assertEquals(0.5f, Ranks.progress(75), 1e-6f)
        assertEquals(null, Ranks.next(20000))
    }

    @Test
    fun detectsStreaks() {
        assertEquals(setOf(GameEvent.DOUBLE), EventDetector.detect(listOf(3), 3))
        assertEquals(setOf(GameEvent.TRIPLE), EventDetector.detect(listOf(2, 3, 3), 3))
        assertEquals(setOf(GameEvent.QUAD, GameEvent.MAX_FACE), EventDetector.detect(listOf(6, 6, 6), 6))
        assertTrue(EventDetector.detect(listOf(6, 6, 6, 6), 6).none { it == GameEvent.QUAD || it == GameEvent.DOUBLE })
    }

    @Test
    fun detectsCombos() {
        assertTrue(GameEvent.LADDER in EventDetector.detect(listOf(2, 3), 4))
        assertTrue(GameEvent.LADDER !in EventDetector.detect(listOf(4, 3), 2))
        assertTrue(GameEvent.OPPOSITES in EventDetector.detect(listOf(5), 2))
        assertTrue(GameEvent.FULL_SET in EventDetector.detect(listOf(3, 1, 6, 2, 5), 4))
        assertTrue(GameEvent.FULL_SET !in EventDetector.detect(listOf(3, 1, 6, 2, 5), 5))
    }

    @Test
    fun eventsDependOnDieSize() {
        assertTrue(GameEvent.MAX_FACE in EventDetector.detect(emptyList(), 20, 20))
        assertTrue(GameEvent.MAX_FACE !in EventDetector.detect(emptyList(), 6, 20))
        assertTrue(GameEvent.OPPOSITES in EventDetector.detect(listOf(8), 13, 20))
        assertTrue(GameEvent.OPPOSITES !in EventDetector.detect(listOf(3), 4, 20))
        assertTrue(GameEvent.FULL_SET in EventDetector.detect(listOf(2, 4, 1), 3, 4))
        assertTrue(GameEvent.FULL_SET !in EventDetector.detect(listOf(2, 4, 2), 3, 4))
        assertTrue(GameEvent.FULL_SET in EventDetector.detect(listOf(11, 3, 19, 7, 14), 2, 20))
    }

    @Test
    fun unlocksTiersOnRoundNumbers() {
        val six = Achievements.all.first { it.event == GameEvent.MAX_FACE }
        val unlocks = Achievements.newUnlocks(mapOf(GameEvent.MAX_FACE to 9), mapOf(GameEvent.MAX_FACE to 10))
        assertEquals(listOf(Unlock(six, 1, 10)), unlocks)
        assertTrue(Achievements.newUnlocks(mapOf(GameEvent.MAX_FACE to 10), mapOf(GameEvent.MAX_FACE to 11)).isEmpty())
        assertEquals(1, Achievements.unlockedTiers(mapOf(GameEvent.MAX_FACE to 49)))
    }
}
