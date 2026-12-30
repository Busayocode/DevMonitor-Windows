package com.aziitech.simregmonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimActivationMetricsTest {
    @Test fun activationIsMtdLessBar48() { assertEquals(80, simActivationValue(100, 20)) }

    @Test fun bar48AloneIsConversionLossAndBar96DoesNotEnterFormula() {
        val mtd = 120
        val bar48 = 15
        val bar96 = 40
        val activation = simActivationValue(mtd, bar48)
        assertEquals(105, activation)
        assertEquals(15, bar48)
        assertEquals(87.5, activation!! * 100.0 / mtd, 0.0001)
        assertEquals(105, mtd - bar48) // Bar 96 is intentionally excluded.
    }

    @Test fun missingBar48DoesNotInventActivationValue() { assertNull(simActivationValue(100, null)) }
}
