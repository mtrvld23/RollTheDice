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
    fun detectsSetThrows() {
        fun detect(values: List<Int>, sides: List<Int>) = SetEventDetector.detect(values, sides, 10)
        // Jackpot: every die at its own maximum, mixed dice too.
        assertTrue(GameEvent.SET_JACKPOT in detect(listOf(6, 20), listOf(6, 20)))
        assertTrue(GameEvent.SET_JACKPOT !in detect(listOf(6, 19), listOf(6, 20)))
        // Unison: the same number on every die, from two dice on.
        assertTrue(GameEvent.SET_UNISON in detect(listOf(4, 4), listOf(6, 8)))
        assertTrue(GameEvent.SET_UNISON !in detect(listOf(4, 5), listOf(6, 6)))
        // Straight: three or more consecutive different numbers, in any order.
        assertTrue(GameEvent.SET_STRAIGHT in detect(listOf(5, 3, 4), listOf(6, 6, 6)))
        assertTrue(GameEvent.SET_STRAIGHT !in detect(listOf(3, 4), listOf(6, 6)))
        assertTrue(GameEvent.SET_STRAIGHT !in detect(listOf(3, 4, 4), listOf(6, 6, 6)))
        assertTrue(GameEvent.SET_STRAIGHT !in detect(listOf(2, 3, 5), listOf(6, 6, 6)))
        // Full table: a throw of the largest set.
        assertTrue(GameEvent.SET_FULL_TABLE in detect(List(10) { 1 }, List(10) { 6 }))
        assertTrue(GameEvent.SET_FULL_TABLE !in detect(List(9) { 1 }, List(9) { 6 }))
        // Big hand: a sum of 50 or more.
        assertTrue(GameEvent.SET_BIG_HAND in detect(listOf(20, 20, 10), listOf(20, 20, 20)))
        assertTrue(GameEvent.SET_BIG_HAND !in detect(listOf(20, 20, 9), listOf(20, 20, 20)))
        // A single die is not a set throw.
        assertTrue(detect(listOf(6), listOf(6)).isEmpty())
    }

    @Test
    fun setAchievementsAreCountedInTotals() {
        val forSets = Achievements.all.filter { it.event.forSets }
        assertEquals(
            listOf(GameEvent.SET_JACKPOT, GameEvent.SET_UNISON, GameEvent.SET_STRAIGHT, GameEvent.SET_FULL_TABLE, GameEvent.SET_BIG_HAND),
            forSets.map { it.event },
        )
        assertEquals(18, forSets.sumOf { it.tiers.size })
        assertEquals(Achievements.all.sumOf { it.tiers.size }, Achievements.totalTiers)
        assertEquals(2, Achievements.unlockedTiers(mapOf(GameEvent.SET_JACKPOT to 5)))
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
