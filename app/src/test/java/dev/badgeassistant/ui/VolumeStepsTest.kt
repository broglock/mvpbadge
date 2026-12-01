package dev.badgeassistant.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeStepsTest {
    @Test fun fractionOfIndex() {
        assertEquals(0f, VolumeSteps.toFraction(0, 25), 0.0001f)
        assertEquals(0.4f, VolumeSteps.toFraction(10, 25), 0.0001f)
        assertEquals(1f, VolumeSteps.toFraction(25, 25), 0.0001f)
    }

    @Test fun fractionClampsAndHandlesNoSteps() {
        assertEquals(1f, VolumeSteps.toFraction(30, 25), 0.0001f)
        assertEquals(0f, VolumeSteps.toFraction(-1, 25), 0.0001f)
        assertEquals(0f, VolumeSteps.toFraction(3, 0), 0.0001f)
    }

    @Test fun indexRoundsToNearestStep() {
        assertEquals(0, VolumeSteps.toIndex(0f, 25))
        assertEquals(10, VolumeSteps.toIndex(0.41f, 25))
        assertEquals(11, VolumeSteps.toIndex(0.43f, 25))
        assertEquals(25, VolumeSteps.toIndex(1f, 25))
    }

    @Test fun indexClamps() {
        assertEquals(0, VolumeSteps.toIndex(-0.5f, 25))
        assertEquals(25, VolumeSteps.toIndex(1.5f, 25))
        assertEquals(0, VolumeSteps.toIndex(0.7f, 0))
    }

    @Test fun percent() {
        assertEquals(0, VolumeSteps.percent(0, 15))
        assertEquals(53, VolumeSteps.percent(8, 15))
        assertEquals(100, VolumeSteps.percent(15, 15))
    }
}
