package uz.pult.sichqoncha.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.PIcon
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.Panel

private val TOPICS = listOf(
    R.string.help_gestures_title to R.string.help_gestures_text,
    R.string.help_program_title to R.string.help_program_text,
    R.string.help_net_title to R.string.help_net_text,
    R.string.help_panel_title to R.string.help_panel_text,
    R.string.help_bt_title to R.string.help_bt_text,
    R.string.help_screen_title to R.string.help_screen_text,
    R.string.help_wake_title to R.string.help_wake_text,
    R.string.help_safety_title to R.string.help_safety_text
)

@Composable
fun HelpScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableIntStateOf(0) }
    Page(stringResource(R.string.help_title), onBack) {
        TOPICS.forEachIndexed { index, (title, text) ->
            Panel(onClick = { open = if (open == index) -1 else index }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(title), modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(8.dp))
                    PIcon(
                        R.drawable.ic_chevron,
                        Modifier
                            .size(20.dp)
                            .rotate(if (open == index) 270f else 90f),
                        MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(open == index) {
                    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
