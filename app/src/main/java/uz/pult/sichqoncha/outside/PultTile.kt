package uz.pult.sichqoncha.outside

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import uz.pult.sichqoncha.PultApp
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.MainActivity

/** Opens the remote from the quick settings; lit while a device is connected. */
class PultTile : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        val link = (application as PultApp).container.hub.state.value
        tile.state = if (link.connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = if (link.connected) link.name else getString(R.string.state_off)
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startActivityAndCollapse(OutsideKey.openApp(this)) else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
}
