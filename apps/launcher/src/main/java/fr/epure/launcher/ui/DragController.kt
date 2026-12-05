package fr.epure.launcher.ui

import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.DragEvent
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import fr.epure.launcher.HomeActivity
import fr.epure.launcher.data.AppEntry
import fr.epure.launcher.data.LauncherState
import fr.epure.launcher.data.Slot
import fr.epure.launcher.databinding.ActivityHomeBinding
import kotlin.math.hypot

/**
 * Glisser-déposer des apps et des dossiers : accueil ↔ accueil (d'une page à l'autre en s'arrêtant
 * au bord de l'écran), tiroir ou dossier → accueil / dossier, et vers la barre « Retirer / Désinstaller ».
 * Une app lâchée au centre d'une autre app de l'accueil crée un dossier ; lâchée sur un dossier,
 * elle y entre. L'appui long soulève l'icône ; relâchée sans avoir bougé, elle ouvre le menu.
 */
class DragController(
    private val home: HomeActivity,
    private val b: ActivityHomeBinding,
) {
    /** Ce qui est en train d'être déplacé : une app, ou un dossier de l'accueil ([folderId]). */
    private class Drag(val app: AppEntry?, val folderId: String?, val source: View, val where: AppMenu.Where) {
        var startX = Float.NaN
        var startY = Float.NaN
        var moved = false
    }

    private sealed interface Target {
        data class Place(val slot: Slot) : Target
        /** Au centre d'une app (nouveau dossier) ou sur un dossier (ajout). */
        data class Combine(val cell: Int) : Target
        data object Remove : Target
        data object Uninstall : Target
    }

    private val density = home.resources.displayMetrics.density
    private val moveThreshold = 14 * density
    private var highlightedZone: TextView? = null
    private val tmp = RectF()

    /** Icône tenue au bord gauche (-1) ou droit (+1) de l'écran : changement de page après un moment. */
    private var edge = 0
    private val edgeWidth = 28 * density
    private val turnPage = object : Runnable {
        override fun run() {
            if (edge == 0) return
            showTarget(null)
            home.goToPage(home.page + edge)
            b.root.postDelayed(this, 900) // toujours au bord : page suivante
        }
    }

    private fun setEdge(e: Int) {
        if (e == edge) return
        edge = e
        b.root.removeCallbacks(turnPage)
        if (e != 0) b.root.postDelayed(turnPage, 550)
    }

    fun attach() {
        b.root.setOnDragListener { _, e -> onDrag(e) }
    }

    /** Démarre le glisser d'une app depuis sa vue (case, tiroir ou dossier ouvert). */
    fun start(app: AppEntry, view: View, where: AppMenu.Where) =
        startDrag(Drag(app, null, view, where), app.key, app.icon)

    /** Démarre le glisser d'un dossier de l'accueil. */
    fun startFolder(id: String, icon: Bitmap, view: View) =
        startDrag(Drag(null, id, view, AppMenu.Where.HOME), LauncherState.folderRef(id), icon)

    private fun startDrag(drag: Drag, label: String, icon: Bitmap) {
        home.popup?.dismiss()
        val data = ClipData.newPlainText("app", label)
        val shadow = IconShadow(icon, drag.source)
        val ok = if (Build.VERSION.SDK_INT >= 24) {
            drag.source.startDragAndDrop(data, shadow, drag, 0)
        } else {
            @Suppress("DEPRECATION")
            drag.source.startDrag(data, shadow, drag, 0)
        }
        if (ok) drag.source.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun onDrag(e: DragEvent): Boolean {
        val drag = e.localState as? Drag ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                drag.source.alpha = 0.3f
                home.dragging = true
                // « Retirer » : seulement pour ce qui est sur l'accueil ou dans un dossier.
                val removable = drag.folderId != null || home.state.locate(drag.app!!.key) != null
                val uninstallable = drag.app != null && drag.app.uninstallable
                b.dropRemove.isVisible = removable
                b.dropUninstall.isVisible = uninstallable
                b.dropBar.isVisible = removable || uninstallable
                b.dropBar.alpha = 0f
            }
            DragEvent.ACTION_DRAG_LOCATION -> {
                if (drag.startX.isNaN()) {
                    drag.startX = e.x
                    drag.startY = e.y
                }
                if (!drag.moved && hypot(e.x - drag.startX, e.y - drag.startY) > moveThreshold) {
                    drag.moved = true
                    when (drag.where) {
                        AppMenu.Where.DRAWER -> home.closeDrawer()
                        AppMenu.Where.FOLDER -> home.closeFolder()
                        else -> Unit
                    }
                    // Une page vide de plus au bout, pour y déposer.
                    home.render()
                    b.dropBar.animate().alpha(1f).setDuration(150).start()
                }
                if (drag.moved) {
                    val w = b.root.width
                    setEdge(if (e.x < edgeWidth) -1 else if (e.x > w - edgeWidth) 1 else 0)
                    showTarget(targetAt(drag, e.x, e.y))
                }
            }
            DragEvent.ACTION_DRAG_EXITED -> { setEdge(0); showTarget(null) }
            DragEvent.ACTION_DROP -> {
                setEdge(0)
                showTarget(null)
                if (!drag.moved) {
                    // Relâchée sans bouger : c'était un appui long « menu ».
                    b.root.post {
                        if (drag.folderId != null) home.showFolderMenu(drag.folderId, drag.source)
                        else home.showAppMenu(drag.app!!, drag.source, drag.where)
                    }
                } else {
                    drop(drag, targetAt(drag, e.x, e.y))
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                setEdge(0)
                showTarget(null)
                drag.source.alpha = 1f
                b.dropBar.animate().cancel()
                b.dropBar.isVisible = false
                // Fin du glisser : la page vide de réserve disparaît, les pages vides se tassent.
                home.dragging = false
                b.root.post { home.render() }
            }
        }
        return true
    }

    private fun drop(drag: Drag, target: Target?) {
        val state = home.state
        val capacity = home.homeCapacity
        val folderId = drag.folderId
        if (target == null) return
        if (folderId != null) {
            when (target) {
                Target.Remove -> {
                    state.removeFolder(folderId)
                    home.toast("Dossier supprimé : ses apps restent dans le tiroir.")
                }
                is Target.Place -> {
                    val slot = target.slot as? Slot.Home ?: run {
                        home.toast("Les dossiers restent sur l'accueil")
                        return
                    }
                    state.moveFolder(folderId, slot.cell, capacity)
                }
                else -> return
            }
        } else {
            val app = drag.app!!
            when (target) {
                Target.Remove -> state.remove(app.key)
                Target.Uninstall -> {
                    home.uninstall(app)
                    return
                }
                is Target.Combine -> state.combine(app.key, target.cell, capacity)
                is Target.Place -> if (!state.place(app.key, target.slot, capacity)) {
                    home.toast("Plus de place sur l'accueil")
                    return
                }
            }
        }
        home.save()
        home.render()
    }

    /** Cible sous le point (coordonnées de la racine). */
    private fun targetAt(drag: Drag, x: Float, y: Float): Target? {
        if (b.dropBar.isVisible) {
            if (b.dropRemove.isVisible && contains(b.dropRemove, x, y)) return Target.Remove
            if (b.dropUninstall.isVisible && contains(b.dropUninstall, x, y)) return Target.Uninstall
        }
        if (b.drawer.isVisible || b.folderPanel.isVisible) return null
        val r = rectOf(b.grid)
        if (!r.contains(x.toInt(), y.toInt())) return null
        val gx = x - r.left
        val gy = y - r.top
        val local = b.grid.cellAt(gx, gy)
        if (local < 0) return null
        val cell = home.page * home.perPage + local

        val occupant = home.state.home[cell]
        val app = drag.app
        if (app != null && occupant != null && occupant != app.key) {
            // Sur un dossier : n'importe où dans la case. Sur une app : seulement près du centre de l'icône.
            if (LauncherState.folderIdOf(occupant) != null) return Target.Combine(cell)
            if (b.grid.iconRect(local, tmp)) {
                tmp.inset(-tmp.width() * 0.25f, -tmp.height() * 0.25f)
                if (tmp.contains(gx, gy)) return Target.Combine(cell)
            }
        }
        return Target.Place(Slot.Home(cell))
    }

    private fun showTarget(t: Target?) {
        val offset = home.page * home.perPage
        when (t) {
            is Target.Combine -> b.grid.setHighlight(t.cell - offset, ring = true)
            is Target.Place -> b.grid.setHighlight((t.slot as? Slot.Home)?.cell?.minus(offset) ?: -1)
            else -> b.grid.setHighlight(-1)
        }

        val zone = when (t) {
            Target.Remove -> b.dropRemove
            Target.Uninstall -> b.dropUninstall
            else -> null
        }
        if (zone !== highlightedZone) {
            highlightedZone?.isActivated = false
            zone?.isActivated = true
            highlightedZone = zone
        }
    }

    private fun rectOf(v: View): Rect = Rect(0, 0, v.width, v.height).also { b.root.offsetDescendantRectToMyCoords(v, it) }

    private fun contains(v: View, x: Float, y: Float) = v.isShown && rectOf(v).contains(x.toInt(), y.toInt())

    /** L'icône seule, un peu agrandie, centrée sous le doigt. */
    private class IconShadow(private val icon: Bitmap, view: View) : View.DragShadowBuilder(view) {
        private val size = (icon.width * 1.2f).toInt()

        override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
            outShadowSize.set(size, size)
            outShadowTouchPoint.set(size / 2, size / 2)
        }

        override fun onDrawShadow(canvas: Canvas) {
            canvas.save()
            canvas.scale(size.toFloat() / icon.width, size.toFloat() / icon.height)
            canvas.drawBitmap(icon, 0f, 0f, null)
            canvas.restore()
        }
    }
}
