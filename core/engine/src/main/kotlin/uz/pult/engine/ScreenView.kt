package uz.pult.engine

data class ScreenPoint(val x: Int, val y: Int)

/**
 * Shows the picture of the computer screen inside a view of the phone and translates touches back to the screen.
 * [zoom] 1 = the whole picture fits; [panX] and [panY] move the picture in view pixels.
 */
data class ScreenView(
    val viewWidth: Float,
    val viewHeight: Float,
    val pictureWidth: Int,
    val pictureHeight: Int,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f
) {
    private val base: Float =
        if (pictureWidth <= 0 || pictureHeight <= 0) 0f else minOf(viewWidth / pictureWidth, viewHeight / pictureHeight)

    val shownWidth: Float get() = pictureWidth * base * zoom
    val shownHeight: Float get() = pictureHeight * base * zoom
    val left: Float get() = (viewWidth - shownWidth) / 2f + panX
    val top: Float get() = (viewHeight - shownHeight) / 2f + panY

    /** Position on the computer screen (0..65535 both ways), or null when the touch is beside the picture. */
    fun toScreen(x: Float, y: Float): ScreenPoint? {
        if (shownWidth <= 0f || shownHeight <= 0f) return null
        val px = (x - left) / shownWidth
        val py = (y - top) / shownHeight
        if (px !in 0f..1f || py !in 0f..1f) return null
        return ScreenPoint((px * PcProtocol.MAX_POSITION).toInt(), (py * PcProtocol.MAX_POSITION).toInt())
    }

    /** Like [toScreen] but a touch beside the picture counts as its nearest edge (for dragging). */
    fun toScreenClamped(x: Float, y: Float): ScreenPoint? {
        if (shownWidth <= 0f || shownHeight <= 0f) return null
        return toScreen(x.coerceIn(left, left + shownWidth), y.coerceIn(top, top + shownHeight))
    }

    /** Zooms by [factor] around the point ([x], [y]) and moves by ([dx], [dy]); the picture never leaves the view. */
    fun transform(x: Float, y: Float, factor: Float, dx: Float, dy: Float): ScreenView {
        val nextZoom = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val real = nextZoom / zoom
        val centerX = viewWidth / 2f
        val centerY = viewHeight / 2f
        val moved = copy(
            zoom = nextZoom,
            panX = (panX - (x - centerX)) * real + (x - centerX) + dx,
            panY = (panY - (y - centerY)) * real + (y - centerY) + dy
        )
        val limitX = maxOf(0f, (moved.shownWidth - viewWidth) / 2f)
        val limitY = maxOf(0f, (moved.shownHeight - viewHeight) / 2f)
        return moved.copy(panX = moved.panX.coerceIn(-limitX, limitX), panY = moved.panY.coerceIn(-limitY, limitY))
    }

    companion object {
        const val MAX_ZOOM = 6f
    }
}
