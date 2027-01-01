package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.PowerAction
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.SectionTitle
import uz.pult.sichqoncha.ui.Segments
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.Tone

private class PowerKey(val action: PowerAction, val label: Int, val icon: Int, val question: Int? = null)

private val POWER_KEYS = listOf(
    PowerKey(PowerAction.LOCK, R.string.power_lock, R.drawable.ic_lock),
    PowerKey(PowerAction.SCREEN_OFF, R.string.power_screen, R.drawable.ic_screen_off),
    PowerKey(PowerAction.SLEEP, R.string.power_sleep, R.drawable.ic_moon),
    PowerKey(PowerAction.RESTART, R.string.power_restart, R.drawable.ic_restart, R.string.power_restart_question),
    PowerKey(PowerAction.SHUTDOWN, R.string.power_shutdown, R.drawable.ic_power, R.string.power_shutdown_question)
)

private val MINUTES = listOf(15, 30, 60, 120)

/** Seconds Windows waits before it restarts or shuts down, so that a mistake can be cancelled. */
private const val GRACE_SECONDS = 10

@Composable
fun PowerPanel(vm: MainViewModel, modifier: Modifier = Modifier) {
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf<PowerKey?>(null) }
    var choice by rememberSaveable { mutableIntStateOf(1) }
    var planned by rememberSaveable { mutableIntStateOf(0) }
    val withProgram = info != null

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Without the program Windows can only be asked through the keyboard, which can not switch the screen off.
        Grid(POWER_KEYS.filter { withProgram || it.action != PowerAction.SCREEN_OFF }, 2) { key, cell ->
            Key(
                stringResource(key.label),
                { if (key.question != null) asking = key else vm.power(key.action) },
                cell.heightIn(min = 92.dp),
                key.icon,
                caption = true
            )
        }
        if (!withProgram) NoteCard(stringResource(R.string.power_typed_note), Tone.WAIT)

        SectionTitle(stringResource(R.string.power_timer))
        Panel {
            Hint(stringResource(R.string.power_timer_text))
            Segments(MINUTES.map { stringResource(R.string.power_minutes, it) to null }, choice, { choice = it })
            MainButton(
                stringResource(R.string.power_timer_start),
                onClick = {
                    planned = MINUTES[choice]
                    vm.power(PowerAction.SHUTDOWN, planned * 60)
                },
                icon = R.drawable.ic_timer
            )
            if (planned > 0) Hint(stringResource(R.string.power_planned, planned), color = MaterialTheme.colorScheme.primary)
            SoftButton(
                stringResource(R.string.power_cancel),
                onClick = {
                    planned = 0
                    vm.power(PowerAction.CANCEL)
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        info?.let { AutostartRow(it.autostart) { on -> vm.setPcAutostart(on) } }
    }

    asking?.let { key ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(key.label)) },
            text = { Text(stringResource(key.question ?: key.label)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.power(key.action, GRACE_SECONDS)
                        asking = null
                    }
                ) { Text(stringResource(R.string.power_confirm)) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
