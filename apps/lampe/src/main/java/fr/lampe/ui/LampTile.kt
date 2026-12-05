package fr.lampe.ui

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import fr.lampe.data.Light
import fr.lampe.data.LightService
import fr.lampe.data.Torch

/** Tuile des réglages rapides (Android 7+) : allume ou éteint la lampe. */
@RequiresApi(Build.VERSION_CODES.N)
class LampTile : TileService() {
    private val update: () -> Unit = { render() }

    override fun onStartListening() {
        Light.listen(update)
        render()
    }

    override fun onStopListening() {
        Light.unlisten(update)
    }

    override fun onClick() {
        if (Torch.id(this) == null) return
        LightService.toggle(this)
    }

    private fun render() {
        val t = qsTile ?: return
        t.state = when {
            Torch.id(this) == null -> Tile.STATE_UNAVAILABLE
            Light.on -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        t.updateTile()
    }
}
