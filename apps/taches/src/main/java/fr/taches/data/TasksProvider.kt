package fr.taches.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import fr.taches.App
import fr.taches.alarm.Scheduler

/**
 * Tâches à échéance pour les autres apps de la suite (Agenda), réservé aux apps signées avec la clé
 * de la suite (permission fr.suite.permission.SUITE, voir le manifeste).
 * - query `content://fr.taches.tasks/tasks?from=aaaammjj&to=aaaammjj` : tâches dont l'échéance est
 *   dans l'intervalle (terminées comprises) ; colonnes [COLUMNS].
 * - update `content://fr.taches.tasks/tasks/<id>` avec `done` = 1 ou 0 : coche (une tâche qui se
 *   répète passe à sa prochaine échéance) ou décoche.
 */
class TasksProvider : ContentProvider() {
    override fun onCreate() = true

    private val db get() = App.instance.db

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val from = uri.getQueryParameter("from")?.toIntOrNull() ?: 0
        val to = uri.getQueryParameter("to")?.toIntOrNull() ?: Int.MAX_VALUE
        val lists = db.lists().associate { it.id to it.name }
        val c = MatrixCursor(COLUMNS)
        db.tasks().filter { it.dueDay in from..to && it.dueDay > 0 }.sortedWith(compareBy({ it.dueDay }, { it.position })).forEach { t ->
            c.addRow(arrayOf<Any>(t.id, t.title, t.dueDay, if (t.done) 1 else 0, lists[t.listId].orEmpty(), t.remindMin, if (t.repeat != Repeat.NONE) 1 else 0))
        }
        context?.contentResolver?.let { c.setNotificationUri(it, BASE) }
        return c
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
        val id = uri.lastPathSegment?.toLongOrNull() ?: return 0
        val done = values?.getAsInteger("done") ?: return 0
        val t = db.task(id) ?: return 0
        val now = System.currentTimeMillis()
        val updated = if (done == 1) Tasks.complete(t, now, Tasks.today(now)) else t.copy(doneAt = 0)
        db.save(updated)
        context?.let { Scheduler.changed(it, id); it.contentResolver.notifyChange(BASE, null) }
        return 1
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "fr.taches.tasks"
        val BASE: Uri = Uri.parse("content://$AUTHORITY/tasks")
        val COLUMNS = arrayOf("_id", "title", "due_day", "done", "list", "remind_min", "repeats")
    }
}
