package uz.pult.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchpadGesturesTest {
    private fun engine(gestures: Boolean = true) =
        TouchpadEngine(TouchpadConfig(sensitivity = 1f, acceleration = false, density = 1f, gestures = gestures))

    /** Moves the fingers from [from] to [to] in small steps, as a real screen reports it. */
    private fun slide(e: TouchpadEngine, from: List<Pair<Float, Float>>, to: List<Pair<Float, Float>>, steps: Int = 20): List<PointerAction> {
        val out = ArrayList<PointerAction>()
        // Fingers land one after another.
        for (count in 1..from.size) {
            out += e.onFrame(from.take(count).mapIndexed { i, p -> TouchPoint(i, p.first, p.second) }, count * 10L)
        }
        for (step in 1..steps) {
            val part = step / steps.toFloat()
            val points = from.indices.map { i ->
                TouchPoint(i, from[i].first + (to[i].first - from[i].first) * part, from[i].second + (to[i].second - from[i].second) * part)
            }
            out += e.onFrame(points, 100L + step * 16L)
        }
        out += e.onFrame(emptyList(), 1000L)
        return out
    }

    @Test
    fun fingersApartZoomIn() {
        val out = slide(engine(), listOf(100f to 100f, 140f to 100f), listOf(40f to 100f, 200f to 100f))
        assertTrue(out.toString(), out.isNotEmpty() && out.all { it is PointerAction.Zoom && it.notches > 0 })
        assertEquals(4, out.sumOf { (it as PointerAction.Zoom).notches })
    }

    @Test
    fun fingersTogetherZoomOut() {
        val out = slide(engine(), listOf(40f to 100f, 200f to 100f), listOf(100f to 100f, 140f to 100f))
        assertTrue(out.toString(), out.isNotEmpty() && out.all { it is PointerAction.Zoom && it.notches < 0 })
    }

    @Test
    fun parallelFingersOnlyScroll() {
        val out = slide(engine(), listOf(100f to 100f, 160f to 100f), listOf(100f to 300f, 168f to 300f))
        assertTrue(out.toString(), out.isNotEmpty() && out.all { it is PointerAction.Scroll })
    }

    @Test
    fun threeFingerSwipesFireOnce() {
        val start = listOf(100f to 200f, 160f to 200f, 220f to 200f)
        fun moved(dx: Float, dy: Float) = start.map { it.first + dx to it.second + dy }
        assertEquals(listOf<PointerAction>(PointerAction.Swipe(SwipeDirection.UP)), slide(engine(), start, moved(5f, -150f)))
        assertEquals(listOf<PointerAction>(PointerAction.Swipe(SwipeDirection.DOWN)), slide(engine(), start, moved(0f, 150f)))
        assertEquals(listOf<PointerAction>(PointerAction.Swipe(SwipeDirection.LEFT)), slide(engine(), start, moved(-150f, 20f)))
        assertEquals(listOf<PointerAction>(PointerAction.Swipe(SwipeDirection.RIGHT)), slide(engine(), start, moved(150f, 0f)))
    }

    @Test
    fun gesturesCanBeSwitchedOff() {
        val zoom = slide(engine(false), listOf(100f to 100f, 140f to 100f), listOf(40f to 100f, 200f to 100f))
        assertTrue(zoom.toString(), zoom.isEmpty())
        val swipe = slide(engine(false), listOf(1f to 1f, 9f to 1f, 18f to 1f), listOf(200f to 1f, 209f to 1f, 218f to 1f))
        assertTrue(swipe.toString(), swipe.isEmpty())
    }
}
