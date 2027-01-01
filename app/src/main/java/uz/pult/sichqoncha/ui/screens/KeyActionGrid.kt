package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uz.pult.sichqoncha.ui.KeyAction
import uz.pult.sichqoncha.ui.MainViewModel

@Composable
fun KeyActionGrid(
    actions: List<KeyAction>,
    vm: MainViewModel,
    columns: Int,
    haptics: Boolean,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 48.dp
) {
    val feedback = LocalHapticFeedback.current
    Grid(actions, columns, modifier) { action, cell ->
        Key(
            text = stringResource(action.label),
            icon = action.icon,
            caption = action.caption,
            onClick = {
                if (haptics) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.sendAction(action)
            },
            modifier = cell.heightIn(min = keyHeight)
        )
    }
}

/** Lays out [items] in rows of [columns] equal cells. */
@Composable
fun <T> Grid(items: List<T>, columns: Int, modifier: Modifier = Modifier, cell: @Composable (T, Modifier) -> Unit) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in items.chunked(columns)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (item in row) cell(item, Modifier.weight(1f))
                repeat(columns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

/** One key of the remote. */
@Composable
fun Key(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null, caption: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = scheme.secondaryContainer,
        contentColor = scheme.onSecondaryContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
        ) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = if (caption) null else text, modifier = Modifier.size(24.dp))
            }
            if (icon == null || caption) {
                Text(
                    text,
                    style = if (caption) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
