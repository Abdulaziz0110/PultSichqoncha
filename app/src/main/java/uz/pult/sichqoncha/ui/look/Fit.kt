package uz.pult.sichqoncha.ui.look

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Words on a key. They get smaller rather than lose their end or break in the middle of a word: phones are narrow and
 * many people use large letters. Two [lines] are used only when one line would become too small.
 */
@Composable
fun Fit(text: String, style: TextStyle, modifier: Modifier = Modifier, lines: Int = 1, color: Color = Color.Unspecified, align: TextAlign = TextAlign.Center) {
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val shown = remember { mutableStateOf<TextLayoutResult?>(null, neverEqualPolicy()) }
    val ink = color.takeOrElse { LocalContentColor.current }
    val policy = remember(text, style, lines, align, measurer) { FitPolicy(text, style.copy(textAlign = align), lines, measurer, shown) }
    Layout(
        content = {},
        modifier = modifier
            .semantics { this.text = AnnotatedString(text) }
            .drawBehind {
                shown.value?.let {
                    val x = if (align == TextAlign.Center) (size.width - it.size.width) / 2 else if (align == TextAlign.End) size.width - it.size.width else 0f
                    drawText(it, ink, Offset(x, (size.height - it.size.height) / 2))
                }
            },
        measurePolicy = policy
    )
}

private class FitPolicy(
    private val text: String,
    private val style: TextStyle,
    private val lines: Int,
    private val measurer: TextMeasurer,
    private val shown: MutableState<TextLayoutResult?>
) : MeasurePolicy {
    private fun measured(scale: Float, lines: Int, width: Int): TextLayoutResult = measurer.measure(
        text, style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale), TextOverflow.Ellipsis, lines > 1, lines, Constraints(maxWidth = width)
    )

    /** True when nothing is cut off and no word is broken. */
    private fun whole(r: TextLayoutResult): Boolean = !r.hasVisualOverflow && (0 until r.lineCount).none { r.isLineEllipsized(it) } && (0 until r.lineCount - 1).all { i ->
        val end = r.getLineEnd(i)
        end >= text.length || text[end - 1].isWhitespace() || text[end - 1] == '-' || text[end].isWhitespace()
    }

    private fun fitted(width: Int): TextLayoutResult {
        if (width == Constraints.Infinity) return measured(1f, 1, width)
        val oneLine = if (lines > 1) 0.86f else LEAST
        var scale = 1f
        while (scale >= oneLine) {
            measured(scale, 1, width).let { if (whole(it)) return it }
            scale -= STEP
        }
        if (lines > 1) {
            scale = 1f
            while (scale >= LEAST) {
                measured(scale, lines, width).let { if (whole(it)) return it }
                scale -= STEP
            }
        }
        return measured(LEAST, lines, width)
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val result = fitted(constraints.maxWidth)
        shown.value = result
        return layout(result.size.width.coerceIn(constraints.minWidth, constraints.maxWidth), result.size.height.coerceIn(constraints.minHeight, constraints.maxHeight)) {}
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = fitted(width).size.height
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = fitted(width).size.height
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = 0
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = measured(1f, 1, Constraints.Infinity).size.width

    private companion object {
        const val LEAST = 0.55f
        const val STEP = 0.07f
    }
}

/** Lays out its elements in rows of [columns] equal cells; the cells of a row are equally high. */
@Composable
fun Cells(columns: Int, modifier: Modifier = Modifier, gap: Dp = 8.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val space = gap.roundToPx()
        val width = ((constraints.maxWidth - space * (columns - 1)) / columns).coerceAtLeast(0)
        val rows = measurables.chunked(columns).map { row ->
            val height = row.maxOf { it.minIntrinsicHeight(width) }
            height to row.map { it.measure(Constraints.fixed(width, height)) }
        }
        layout(constraints.maxWidth, rows.sumOf { it.first } + space * (rows.size - 1).coerceAtLeast(0)) {
            var y = 0
            for ((height, row) in rows) {
                row.forEachIndexed { i, item -> item.placeRelative(i * (width + space), y) }
                y += height + space
            }
        }
    }
}

/** [Cells] for a list; every [cell] is one element. */
@Composable
fun <T> Grid(items: List<T>, columns: Int, modifier: Modifier = Modifier, gap: Dp = 8.dp, cell: @Composable (T) -> Unit) =
    Cells(columns, modifier, gap) { for (item in items) cell(item) }
