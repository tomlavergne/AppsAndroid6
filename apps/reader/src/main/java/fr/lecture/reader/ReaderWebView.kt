package fr.lecture.reader

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView

/**
 * WebView du lecteur : ajoute « Surligner » et « Note » au menu de sélection de texte du
 * système, en gardant ses propres actions (copier, partager…).
 */
class ReaderWebView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : WebView(ctx, attrs) {
    class Action(val title: String, val run: (ActionMode) -> Unit)

    var selectionActions: List<Action> = emptyList()

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionMode(wrap(callback), type)

    override fun startActionMode(callback: ActionMode.Callback): ActionMode? =
        super.startActionMode(wrap(callback))

    private fun wrap(cb: ActionMode.Callback): ActionMode.Callback = object : ActionMode.Callback2() {
        /**
         * Nos actions en tête : le menu est vidé puis reconstruit, nos entrées d'abord, celles du
         * système ensuite avec leurs identifiants (le WebView les reconnaît au clic).
         */
        private fun addOurs(menu: Menu) {
            class Saved(val group: Int, val id: Int, val title: CharSequence?, val icon: android.graphics.drawable.Drawable?, val visible: Boolean, val enabled: Boolean)
            val system = (0 until menu.size()).map { menu.getItem(it) }
                .filter { it.itemId !in ID_BASE until ID_BASE + selectionActions.size }
                .map { Saved(it.groupId, it.itemId, it.title, it.icon, it.isVisible, it.isEnabled) }
            menu.clear()
            selectionActions.forEachIndexed { i, a ->
                menu.add(Menu.NONE, ID_BASE + i, i, a.title).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            }
            system.forEachIndexed { k, s ->
                menu.add(s.group, s.id, 100 + k, s.title).apply {
                    icon = s.icon
                    isVisible = s.visible
                    isEnabled = s.enabled
                    setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
            }
        }

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean =
            cb.onCreateActionMode(mode, menu).also { addOurs(menu) }

        // Chrome reconstruit parfois son menu ici : on y remet nos actions.
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            cb.onPrepareActionMode(mode, menu)
            addOurs(menu)
            return true // menu modifié : la barre flottante doit être reconstruite avec nos actions
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val i = item.itemId - ID_BASE
            if (i in selectionActions.indices) {
                selectionActions[i].run(mode)
                return true
            }
            return cb.onActionItemClicked(mode, item)
        }

        override fun onDestroyActionMode(mode: ActionMode) = cb.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (cb is ActionMode.Callback2) cb.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
        }
    }

    private companion object {
        const val ID_BASE = 0x4c450000
    }
}
