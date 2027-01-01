package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.data.ThemeMode
import uz.pult.sichqoncha.data.VolumeKeysMode
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.SectionTitle
import uz.pult.sichqoncha.ui.Segments

@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    Page(stringResource(R.string.settings_title), onBack) {
        SectionTitle(stringResource(R.string.set_group_look))
        Segments(
            listOf(
                stringResource(R.string.theme_system) to null,
                stringResource(R.string.theme_light) to null,
                stringResource(R.string.theme_dark) to null
            ),
            s.theme.ordinal,
            { index -> vm.updateSettings { it.copy(theme = ThemeMode.entries[index]) } }
        )

        SectionTitle(stringResource(R.string.set_group_mouse))
        Panel {
            SliderRow(stringResource(R.string.set_sensitivity, s.sensitivity), s.sensitivity, SettingsStore.MIN_SENSITIVITY..SettingsStore.MAX_SENSITIVITY) { v ->
                vm.updateSettings { it.copy(sensitivity = v) }
            }
            SliderRow(stringResource(R.string.set_scroll, s.scrollSpeed), s.scrollSpeed, SettingsStore.MIN_SCROLL..SettingsStore.MAX_SCROLL) { v ->
                vm.updateSettings { it.copy(scrollSpeed = v) }
            }
            SliderRow(stringResource(R.string.set_air, s.airSensitivity), s.airSensitivity, SettingsStore.MIN_AIR..SettingsStore.MAX_AIR) { v ->
                vm.updateSettings { it.copy(airSensitivity = v) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow(stringResource(R.string.set_accel), stringResource(R.string.set_accel_text), s.acceleration) { v -> vm.updateSettings { it.copy(acceleration = v) } }
            ToggleRow(stringResource(R.string.set_natural), stringResource(R.string.set_natural_text), s.naturalScroll) { v -> vm.updateSettings { it.copy(naturalScroll = v) } }
            ToggleRow(stringResource(R.string.set_tap), stringResource(R.string.set_tap_text), s.tapToClick) { v -> vm.updateSettings { it.copy(tapToClick = v) } }
            ToggleRow(stringResource(R.string.set_gestures), stringResource(R.string.set_gestures_text), s.gestures) { v -> vm.updateSettings { it.copy(gestures = v) } }
        }

        SectionTitle(stringResource(R.string.set_volume_keys))
        Segments(
            listOf(
                stringResource(R.string.volume_off) to null,
                stringResource(R.string.volume_volume) to null,
                stringResource(R.string.volume_slides) to null
            ),
            s.volumeKeys.ordinal,
            { index -> vm.updateSettings { it.copy(volumeKeys = VolumeKeysMode.entries[index]) } }
        )
        Hint(stringResource(R.string.set_volume_keys_text))

        SectionTitle(stringResource(R.string.set_group_other))
        Panel {
            ToggleRow(stringResource(R.string.set_auto), stringResource(R.string.set_auto_text), s.autoReconnect) { v -> vm.updateSettings { it.copy(autoReconnect = v) } }
            ToggleRow(stringResource(R.string.set_keep_on), null, s.keepScreenOn) { v -> vm.updateSettings { it.copy(keepScreenOn = v) } }
            ToggleRow(stringResource(R.string.set_haptics), null, s.haptics) { v -> vm.updateSettings { it.copy(haptics = v) } }
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun ToggleRow(label: String, text: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = value, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (text != null) Hint(text)
        }
        Switch(checked = value, onCheckedChange = null)
    }
}
