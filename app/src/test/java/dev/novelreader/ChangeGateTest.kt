package dev.novelreader

import org.junit.Assert.*
import org.junit.Test

class ChangeGateTest {
    @Test fun waitsForTypingAndSuppressesDuplicates() {
        val gate = ChangeGate()
        assertFalse(gate.ready(1, 0))
        assertFalse(gate.ready(2, 300))
        assertFalse(gate.ready(2, 649))
        assertTrue(gate.ready(2, 650))
        assertFalse(gate.ready(2, 9000))
    }

    @Test fun briefChangeDoesNotRepeatPriorText() {
        val gate = ChangeGate()
        gate.ready(42, 0)
        assertTrue(gate.ready(42, 400))
        assertFalse(gate.ready(43, 500))
        assertFalse(gate.ready(42, 800))
        assertFalse(gate.ready(42, 1300))
    }

    @Test fun animationHasDeadline() {
        val gate = ChangeGate()
        for (i in 0L..8L) assertFalse(gate.ready(i, i * 200))
        assertTrue(gate.ready(9, 1800))
    }

    @Test fun ignoresLowBitsButDetectsNewInk() {
        val blank = sampleHash(64, 32) { _, _ -> 0 }
        assertEquals(blank, sampleHash(64, 32) { _, _ -> 0x070707 })
        assertNotEquals(blank, sampleHash(64, 32) { x, _ -> if (x == 8) 0xffffff else 0 })
    }
}
