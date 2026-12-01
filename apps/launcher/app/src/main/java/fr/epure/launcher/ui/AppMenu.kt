package fr.epure.launcher.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.epure.launcher.HomeActivity
import fr.epure.launcher.data.AppEntry
import fr.epure.launcher.data.LauncherState
import fr.epure.launcher.data.Slot

/** Menus de l'appui long : sur une app, ou sur le fond de l'accueil. */
class AppMenu(private val home: HomeActivity) {

    enum class Where { HOME, DRAWER, DOCK, FOLDER }

    private val state get() = home.state

    fun showForApp(app: AppEntry, anchor: View, where: Where) {
        val pm = PopupMenu(home, anchor, Gravity.NO_GRAVITY)
        val m = pm.menu
        val key = app.key

        when (state.locate(key)) {
            is Slot.Home -> m.add(0, FAV_REMOVE, 0, "Retirer de l'accueil")
            is Slot.Folder -> {
                m.add(0, FAV_REMOVE, 0, "Retirer du dossier")
                m.add(0, FAV_ADD, 0, "Sortir sur l'accueil")
            }
            else -> m.add(0, FAV_ADD, 0, "Ajouter à l'accueil")
        }

        val dock = m.addSubMenu(0, 0, 1, if (where == Where.DOCK) "Changer d'emplacement" else "Mettre dans le dock")
        for (slot in 0 until LauncherState.DOCK_SIZE) {
            val current = state.dock[slot]?.let { k -> home.apps.firstOrNull { it.key == k } }
            val name = current?.let { home.labelOf(it) } ?: "vide"
            dock.add(0, DOCK_BASE + slot, slot, "Emplacement ${slot + 1} · $name")
        }
        if (state.dockSlotOf(key) >= 0) m.add(0, DOCK_REMOVE, 2, "Retirer du dock")

        m.add(0, RENAME, 3, "Renommer…")
        if (where != Where.DOCK) {
            if (key in state.hidden) m.add(0, UNHIDE, 4, "Afficher dans le tiroir")
            else m.add(0, HIDE, 4, "Masquer du tiroir")
        }
        m.add(0, INFO, 5, "Infos de l'app")
        if (!app.isSystem) m.add(0, UNINSTALL, 6, "Désinstaller")

        pm.setOnMenuItemClickListener { item ->
            when (val id = item.itemId) {
                FAV_ADD -> {
                    if (!state.addToHome(key, home.homeCapacity)) {
                        home.toast("Plus de place sur l'accueil")
                        return@setOnMenuItemClickListener true
                    }
                    if (where == Where.DRAWER) home.closeDrawer()
                }
                FAV_REMOVE -> state.remove(key)
                in DOCK_BASE until DOCK_BASE + LauncherState.DOCK_SIZE ->
                    state.place(key, Slot.Dock(id - DOCK_BASE), home.homeCapacity)
                DOCK_REMOVE -> state.removeFromDock(key)
                RENAME -> { rename(app); return@setOnMenuItemClickListener true }
                HIDE -> {
                    state.hide(key)
                    home.toast("Masquée. Appui long sur le fond de l'accueil pour la réafficher.")
                }
                UNHIDE -> state.unhide(key)
                INFO -> { home.openAppInfo(app); return@setOnMenuItemClickListener true }
                UNINSTALL -> {
                    home.uninstall(app)
                    return@setOnMenuItemClickListener true
                }
                else -> return@setOnMenuItemClickListener false
            }
            home.save()
            home.render()
            true
        }
        show(pm)
    }

    /** Appui long (relâché sans bouger) sur un dossier de l'accueil. */
    fun showForFolder(id: String, anchor: View) {
        val pm = PopupMenu(home, anchor, Gravity.NO_GRAVITY)
        pm.menu.add(0, FOLDER_RENAME, 0, "Renommer…")
        pm.menu.add(0, FOLDER_DISSOLVE, 1, "Défaire le dossier")
        pm.menu.add(0, FOLDER_DELETE, 2, "Supprimer le dossier")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                FOLDER_RENAME -> { renameFolder(id); return@setOnMenuItemClickListener true }
                FOLDER_DISSOLVE -> state.dissolveFolder(id, home.homeCapacity)
                FOLDER_DELETE -> {
                    state.removeFolder(id)
                    home.toast("Dossier supprimé : ses apps restent dans le tiroir.")
                }
            }
            home.save()
            home.render()
            true
        }
        show(pm)
    }

    fun renameFolder(id: String) {
        val folder = state.folders[id] ?: return
        val input = EditText(home).apply {
            setText(folder.name)
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        val pad = (20 * home.resources.displayMetrics.density).toInt()
        val box = FrameLayout(home).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        MaterialAlertDialogBuilder(home)
            .setTitle("Nom du dossier")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                state.renameFolder(id, input.text.toString())
                home.save(); home.render()
            }
            .setNegativeButton("Annuler", null)
            .show()
        input.requestFocus()
    }

    /** Appui long sur une zone vide de l'accueil. */
    fun showLauncherMenu(anchor: View, rawX: Float, rawY: Float) {
        val loc = IntArray(2)
        (anchor.parent as View).getLocationOnScreen(loc)
        anchor.translationX = rawX - loc[0]
        anchor.translationY = rawY - loc[1]

        val pm = PopupMenu(home, anchor, Gravity.NO_GRAVITY)
        val m = pm.menu
        m.add(0, WALLPAPER, 0, "Fond…")
        m.add(0, HIDDEN_LIST, 1, "Apps masquées (${state.hidden.size})").isEnabled = state.hidden.isNotEmpty()
        m.add(0, COLUMNS, 2, if (state.columns == 4) "Passer à 5 colonnes" else "Passer à 4 colonnes")
        m.add(0, LARGE_ICONS, 3, "Grandes icônes").apply { isCheckable = true; isChecked = state.largeIcons }
        m.add(0, LABELS, 4, "Noms sous les icônes").apply { isCheckable = true; isChecked = state.showLabels }
        m.add(0, SYSTEM_SETTINGS, 5, "Paramètres Android")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                WALLPAPER -> showBackgroundDialog()
                HIDDEN_LIST -> showHiddenDialog()
                COLUMNS -> {
                    state.changeColumns(if (state.columns == 4) 5 else 4)
                    home.save()
                    home.render()
                }
                LARGE_ICONS -> {
                    state.largeIcons = !state.largeIcons
                    home.save()
                    home.render()
                }
                LABELS -> {
                    state.showLabels = !state.showLabels
                    home.save()
                    home.render()
                }
                SYSTEM_SETTINGS -> home.start(Intent(Settings.ACTION_SETTINGS))
            }
            true
        }
        show(pm)
    }

    private fun show(pm: PopupMenu) {
        home.popup?.dismiss()
        home.popup = pm
        pm.setOnDismissListener { if (home.popup === pm) home.popup = null }
        pm.show()
    }

    private fun rename(app: AppEntry) {
        val input = EditText(home).apply {
            setText(home.labelOf(app))
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        val pad = (20 * home.resources.displayMetrics.density).toInt()
        val box = FrameLayout(home).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        MaterialAlertDialogBuilder(home)
            .setTitle("Renommer")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                state.rename(app.key, input.text.toString(), app.originalLabel)
                home.save(); home.render()
            }
            .setNeutralButton("Nom d'origine") { _, _ ->
                state.rename(app.key, null)
                home.save(); home.render()
            }
            .setNegativeButton("Annuler", null)
            .show()
        input.requestFocus()
    }

    /** Fond d'écran Android, ou une couleur unie (noir absolu compris), ou changer l'image. */
    private fun showBackgroundDialog() {
        class Choice(val label: String, val color: Int?, val pickImage: Boolean = false)
        val choices = listOf(Choice("Fond d'écran Android", null)) +
            BACKGROUNDS.map { (name, rgb) -> Choice(name, rgb or 0xFF000000.toInt()) } +
            Choice("Changer l'image du fond d'écran…", null, pickImage = true)
        val current = state.backgroundColor
        val density = home.resources.displayMetrics.density
        val dp = { v: Int -> (v * density).toInt() }

        val adapter = object : BaseAdapter() {
            override fun getCount() = choices.size
            override fun getItem(i: Int) = choices[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convertView: View?, parent: ViewGroup): View {
                val c = choices[i]
                val tv = (convertView as? TextView) ?: TextView(home).apply {
                    setPadding(dp(24), dp(14), dp(24), dp(14))
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    compoundDrawablePadding = dp(16)
                    gravity = Gravity.CENTER_VERTICAL
                }
                val selected = !c.pickImage && c.color == current
                tv.text = if (selected) "${c.label}  ✓" else c.label
                tv.alpha = if (c.pickImage) 0.75f else 1f
                // Pastille : la couleur, cerclée de gris pour rester visible sur le noir ; anneau vide pour le fond d'écran.
                val swatch = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setSize(dp(28), dp(28))
                    setColor(c.color ?: Color.TRANSPARENT)
                    setStroke(dp(if (selected) 2 else 1), if (selected) Color.WHITE else 0x66FFFFFF)
                }
                tv.setCompoundDrawablesRelativeWithIntrinsicBounds(if (c.pickImage) null else swatch, null, null, null)
                if (c.pickImage) tv.setPaddingRelative(dp(24 + 28 + 16), dp(14), dp(24), dp(14))
                else tv.setPaddingRelative(dp(24), dp(14), dp(24), dp(14))
                return tv
            }
        }

        MaterialAlertDialogBuilder(home)
            .setTitle("Fond")
            .setAdapter(adapter) { _, i ->
                val c = choices[i]
                state.backgroundColor = c.color
                home.save()
                home.render()
                if (c.pickImage) home.start(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Fond d'écran"))
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showHiddenDialog() {
        val hidden = home.apps.filter { it.key in state.hidden }.sortedBy { home.labelOf(it).lowercase() }
        if (hidden.isEmpty()) return
        val checked = BooleanArray(hidden.size) { true }
        MaterialAlertDialogBuilder(home)
            .setTitle("Apps masquées")
            .setMultiChoiceItems(hidden.map { home.labelOf(it) }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("OK") { _, _ ->
                hidden.forEachIndexed { i, app -> if (!checked[i]) state.unhide(app.key) }
                home.save(); home.render()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private companion object {
        const val FAV_ADD = 1
        const val FAV_REMOVE = 2
        const val DOCK_REMOVE = 3
        const val RENAME = 4
        const val HIDE = 5
        const val UNHIDE = 6
        const val INFO = 7
        const val UNINSTALL = 8
        const val DOCK_BASE = 100
        const val FOLDER_RENAME = 30
        const val FOLDER_DISSOLVE = 31
        const val FOLDER_DELETE = 32
        const val WALLPAPER = 20

        /** Teintes sombres, du noir absolu (écran éteint sur AMOLED) aux couleurs profondes. */
        val BACKGROUNDS = listOf(
            "Noir absolu" to 0x000000,
            "Graphite" to 0x1C1C1E,
            "Ardoise" to 0x263238,
            "Bleu nuit" to 0x0D1B2A,
            "Pétrole" to 0x0B2E33,
            "Vert forêt" to 0x13261B,
            "Bordeaux" to 0x2B0F16,
            "Prune" to 0x24132E,
            "Brun" to 0x2A1E16,
        )
        const val HIDDEN_LIST = 21
        const val COLUMNS = 22
        const val SYSTEM_SETTINGS = 23
        const val LARGE_ICONS = 24
        const val LABELS = 25
    }
}
