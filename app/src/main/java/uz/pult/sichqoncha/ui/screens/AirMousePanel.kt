package uz.pult.sichqoncha.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Tone

/** "Air mouse": hold the big button and turn the phone like a TV remote. */
@Composable
fun AirMousePanel(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val gyro = remember { sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) }

    DisposableEffect(sensorManager, gyro) {
        var last = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = event.timestamp
                if (last != 0L) {
                    val dt = (now - last) / 1_000_000_000f
                    vm.onGyro(event.values[0], event.values[2], dt)
                }
                last = now
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensorManager != null && gyro != null) {
            sensorManager.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose {
            sensorManager?.unregisterListener(listener)
            vm.setAirActive(false)
        }
    }

    Column(
        modifier = modifier
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (gyro == null) {
            NoteCard(stringResource(R.string.air_no_gyro), Tone.BAD)
            return@Column
        }
        Text(stringResource(R.string.air_hint), style = MaterialTheme.typography.bodyMedium)
        HoldButton(
            label = stringResource(R.string.air_hold),
            haptics = haptics,
            onDown = { vm.setAirActive(true) },
            onUp = { vm.setAirActive(false) },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
        MouseButtons(
            vm,
            haptics,
            Modifier
                .fillMaxWidth()
                .height(72.dp),
            middle = false
        )
    }
}
