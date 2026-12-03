package fr.store.ui

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.store.App
import fr.store.Task
import fr.store.data.Entry
import fr.store.data.Hash
import fr.store.data.Repo
import fr.store.data.State
import fr.store.install.Installer
import kotlinx.coroutines.launch

/** Ce que montrent la liste et la fiche pour une app. */
object Ui {
    enum class Action { INSTALL, UPDATE, OPEN, NONE }

    fun action(ctx: Context, e: Entry): Action = when (e.state) {
        State.NOT_INSTALLED -> Action.INSTALL
        State.UPDATE -> Action.UPDATE
        State.UP_TO_DATE, State.WITHDRAWN -> if (Repo.launchable(ctx, e.pkg)) Action.OPEN else Action.NONE
        State.UNAVAILABLE -> Action.NONE
    }

    fun label(a: Action, task: Task?): String? = when {
        task is Task.Downloading -> if (task.progress >= 0) "${task.progress} %" else "…"
        task is Task.Installing -> "Installation…"
        a == Action.INSTALL -> "Installer"
        a == Action.UPDATE -> "Mettre à jour"
        a == Action.OPEN -> "Ouvrir"
        else -> null
    }

    fun busy(task: Task?) = task is Task.Downloading || task is Task.Installing

    /** Ligne d'état : versions, taille, ou erreur. */
    fun meta(e: Entry, task: Task?): String {
        if (task is Task.Failed) return "Échec : ${task.message}"
        val b = e.best
        val size = b?.let { Hash.size(it.size) }.orEmpty()
        fun withSize(s: String) = if (size.isEmpty()) s else "$s · $size"
        return when (e.state) {
            State.NOT_INSTALLED -> withSize("v${b!!.versionName}")
            State.UPDATE -> withSize("v${e.installedName} → v${b!!.versionName}")
            State.UP_TO_DATE -> "Installée · v${e.installedName}"
            State.WITHDRAWN -> "Version retirée, un correctif arrive · v${e.installedName}"
            State.UNAVAILABLE -> "Non disponible pour ce téléphone"
        }
    }

    fun icon(ctx: Context, e: Entry, icon: ImageView, avatar: AvatarView) {
        val d = Repo.icon(ctx, e.pkg)
        if (d != null) {
            icon.setImageDrawable(d); icon.visibility = View.VISIBLE; avatar.visibility = View.GONE
        } else {
            avatar.set(e.app.name, e.pkg, null); avatar.visibility = View.VISIBLE; icon.visibility = View.GONE
        }
    }

    fun progress(p: LinearProgressIndicator, task: Task?) {
        when (task) {
            is Task.Downloading -> {
                p.visibility = View.VISIBLE
                p.isIndeterminate = task.progress < 0
                if (task.progress >= 0) p.setProgressCompat(task.progress, true)
            }
            is Task.Installing -> { p.visibility = View.VISIBLE; p.isIndeterminate = true }
            else -> p.visibility = View.GONE
        }
    }

    /** Bouton principal : installer, mettre à jour ou ouvrir. */
    fun run(ctx: Context, e: Entry) {
        when (action(ctx, e)) {
            Action.INSTALL, Action.UPDATE -> install(ctx, listOf(e))
            Action.OPEN -> ctx.packageManager.getLaunchIntentForPackage(e.pkg)?.let {
                runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            Action.NONE -> {}
        }
    }

    /** Installe à la suite ; le Store passe en dernier, car sa mise à jour le redémarre. */
    fun install(ctx: Context, entries: List<Entry>) {
        val app = App.instance
        val c = ctx.applicationContext
        if (!Installer.allowed(c)) {
            Toast.makeText(ctx, "Autorise d'abord l'installation d'apps", Toast.LENGTH_LONG).show()
            runCatching { ctx.startActivity(Installer.allowIntent(c)) }
            return
        }
        val todo = entries.filter { !busy(app.tasks.value[it.pkg]) }.sortedBy { it.pkg == c.packageName }
        todo.forEach { app.setTask(it.pkg, Task.Downloading(-1)) }
        app.scope.launch { todo.forEach { e -> runCatching { Installer.install(c, e) } } }
    }
}
