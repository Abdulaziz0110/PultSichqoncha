package uz.pult.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

data class AirMouseConfig(
    /** 1.0 = about 600 px for one radian (57 degrees) of turning. */
    val sensitivity: Float = 1f,
    /** Rotation slower than this (rad/s) is treated as hand tremor. */
    val deadZone: Float = 0.03f,
    val acceleration: Boolean = true
)

/**
 * "Air mouse": turns gyroscope rates into cursor movement.
 * The phone is held like a TV remote, top edge pointing at the screen:
 * turning left/right (rotation about the device Z axis) moves the cursor horizontally,
 * tilting the top edge up/down (rotation about the device X axis) moves it vertically.
 */
class AirMouseEngine(private val config: AirMouseConfig = AirMouseConfig()) {
    private var remX = 0f
    private var remY = 0f

    fun reset() {
        remX = 0f
        remY = 0f
    }

    /**
     * [rateX], [rateZ] are gyroscope readings in rad/s (Android sensor axes), [dtSec] the time since the previous
     * reading. Returns the whole-pixel movement, or null when the cursor should not move.
     */
    fun onGyro(rateX: Float, rateZ: Float, dtSec: Float): PointerAction.Move? {
        if (dtSec <= 0f || dtSec > MAX_DT) {
            return null
        }
        val speed = hypot(rateX, rateZ)
        if (speed < config.deadZone) {
            return null
        }
        var gain = BASE_PX_PER_RAD * config.sensitivity.coerceIn(0.2f, 5f)
        if (config.acceleration) {
            gain *= 1f + min(speed, MAX_ACCEL_RATE) * ACCEL_GAIN
        }
        remX += -rateZ * dtSec * gain
        remY += -rateX * dtSec * gain
        val ix = remX.toInt()
        val iy = remY.toInt()
        remX -= ix
        remY -= iy
        if (ix == 0 && iy == 0) {
            return null
        }
        return PointerAction.Move(ix, iy)
    }

    /** True when the rates are small enough to count as "holding still" (for recentering hints). */
    fun isStill(rateX: Float, rateZ: Float): Boolean = abs(rateX) < config.deadZone && abs(rateZ) < config.deadZone

    private companion object {
        const val BASE_PX_PER_RAD = 600f
        const val MAX_ACCEL_RATE = 4f
        const val ACCEL_GAIN = 0.25f
        const val MAX_DT = 0.2f
    }
}
