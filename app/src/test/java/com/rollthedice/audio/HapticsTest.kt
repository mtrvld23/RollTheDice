package com.rollthedice.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class HapticsTest {

    private class FakeOutput(override var hasVibrator: Boolean = true) : Haptics.Output {
        val played = mutableListOf<Haptics.Kind>()
        override fun play(kind: Haptics.Kind, strength: Float) {
            played += kind
        }
    }

    private var now = 1_000L
    private val out = FakeOutput()
    private val haptics = Haptics(out) { now }

    @Test
    fun everyEventVibrates() {
        haptics.tick()
        haptics.impact(9f)
        haptics.land()
        haptics.celebrate()
        assertEquals(listOf(Haptics.Kind.THROW, Haptics.Kind.IMPACT, Haptics.Kind.LAND, Haptics.Kind.CELEBRATE), out.played)
    }

    @Test
    fun switchOffSilencesEverything() {
        haptics.enabled = false
        haptics.tick(); haptics.impact(9f); haptics.land(); haptics.celebrate()
        assertEquals(emptyList<Haptics.Kind>(), out.played)

        haptics.enabled = true
        haptics.tick()
        assertEquals(listOf(Haptics.Kind.THROW), out.played)
    }

    @Test
    fun noVibratorNoCalls() {
        out.hasVibrator = false
        haptics.tick(); haptics.impact(9f); haptics.land(); haptics.celebrate()
        assertEquals(emptyList<Haptics.Kind>(), out.played)
    }

    @Test
    fun weakImpactsOnlySound() {
        haptics.impact(Haptics.MIN_IMPACT - 0.1f)
        assertEquals(emptyList<Haptics.Kind>(), out.played)
    }

    @Test
    fun impactsAreRateLimited() {
        haptics.impact(9f)
        now += Haptics.IMPACT_GAP_MS - 1
        haptics.impact(9f)
        assertEquals(1, out.played.size)
        now += 1
        haptics.impact(9f)
        assertEquals(2, out.played.size)
        // The rate limit is for impacts only: landing right after a hit still vibrates.
        haptics.land()
        assertEquals(Haptics.Kind.LAND, out.played.last())
    }
}
