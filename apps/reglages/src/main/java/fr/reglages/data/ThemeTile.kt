package fr.reglages.data

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import fr.reglages.App

/** Tuile « Mode sombre » du volet des notifications (Android 7+) : bascule le thème de la suite. */
@RequiresApi(24)
class ThemeTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        App.instance.theme.toggle()
        show()
    }

    private fun show() {
        val tile = qsTile ?: return
        val dark = App.instance.theme.isDark()
        tile.state = if (dark) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(fr.reglages.R.string.tile_dark)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (dark) "Activé" else "Désactivé"
        tile.updateTile()
    }
}
