package uz.pult.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirMouseEngineTest {
    @Test
    fun tremorIsIgnored() {
        val e = AirMouseEngine(AirMouseConfig(deadZone = 0.05f))
        assertNull(e.onGyro(0.01f, 0.02f, 0.01f))
    }

    @Test
    fun turningLeftMovesCursorLeftAndTiltingUpMovesUp() {
        val e = AirMouseEngine(AirMouseConfig(acceleration = false))
        val left = e.onGyro(0f, 1f, 0.02f)
        assertNotNull(left)
        assertTrue((left?.dx ?: 0) < 0)
        assertEquals(0, left?.dy ?: -1)
        e.reset()
        val up = e.onGyro(1f, 0f, 0.02f)
        assertTrue((up?.dy ?: 0) < 0)
    }

    @Test
    fun oneRadianIsAbout600Pixels() {
        val e = AirMouseEngine(AirMouseConfig(acceleration = false))
        var sum = 0
        repeat(100) { sum += e.onGyro(0f, -0.5f, 0.02f)?.dx ?: 0 }
        assertEquals(600.0, sum.toDouble(), 2.0)
    }

    @Test
    fun badTimeStepIsIgnored() {
        val e = AirMouseEngine()
        assertNull(e.onGyro(2f, 2f, 0f))
        assertNull(e.onGyro(2f, 2f, 1f))
    }

    @Test
    fun accelerationMakesFastTurnsTravelFurther() {
        val slow = AirMouseEngine(AirMouseConfig(acceleration = true))
        val fast = AirMouseEngine(AirMouseConfig(acceleration = true))
        var a = 0
        var b = 0
        repeat(100) { a += slow.onGyro(0f, -0.5f, 0.02f)?.dx ?: 0 }
        repeat(25) { b += fast.onGyro(0f, -2f, 0.02f)?.dx ?: 0 }
        assertTrue(b > a)
    }
}
