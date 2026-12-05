package fr.agenda.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import fr.agenda.App
import fr.agenda.R
import fr.suite.core.ui.Accent

/** Tout ce qu'affiche l'agenda pour une période : événements, tâches, anniversaires, jours fériés. */
object Sources {
    private val TASKS: Uri = Uri.parse("content://fr.taches.tasks/tasks")

    fun load(ctx: Context, from: Int, to: Int): List<Item> {
        val prefs = App.instance.prefs
        val out = ArrayList<Item>()
        if (Cal.granted(ctx)) out += runCatching { Cal.instances(ctx, from, to) }.getOrDefault(emptyList())
        if (prefs.tasks) out += tasks(ctx, from, to)
        if (prefs.birthdays && contactsGranted(ctx)) out += birthdays(ctx, from, to)
        if (prefs.holidays) {
            val color = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.muted)
            out += Holidays.between(from, to).map { (d, name) -> Item(Kind.HOLIDAY, name, d, color = color) }
        }
        return out
    }

    fun contactsGranted(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** L'app Tâches est installée (et nous laisse lire ses tâches). */
    fun hasTasks(ctx: Context) = ctx.packageManager.resolveContentProvider("fr.taches.tasks", 0) != null

    private fun tasks(ctx: Context, from: Int, to: Int): List<Item> = runCatching {
        val uri = TASKS.buildUpon().appendQueryParameter("from", from.toString()).appendQueryParameter("to", to.toString()).build()
        val color = Accent.primary(ctx)
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val id = c.getColumnIndexOrThrow("_id")
            val title = c.getColumnIndexOrThrow("title")
            val due = c.getColumnIndexOrThrow("due_day")
            val done = c.getColumnIndexOrThrow("done")
            val repeats = c.getColumnIndexOrThrow("repeats")
            buildList {
                while (c.moveToNext()) add(
                    Item(Kind.TASK, c.getString(title).orEmpty(), c.getInt(due), id = c.getLong(id), done = c.getInt(done) == 1, repeats = c.getInt(repeats) == 1, color = color),
                )
            }
        }.orEmpty()
    }.getOrDefault(emptyList()) // Tâches absente, ou ancienne version sans fournisseur

    /** Coche ou décoche une tâche dans l'app Tâches. */
    fun setDone(ctx: Context, taskId: Long, done: Boolean): Boolean = runCatching {
        ctx.contentResolver.update(TASKS.buildUpon().appendPath(taskId.toString()).build(), ContentValues().apply { put("done", if (done) 1 else 0) }, null, null) > 0
    }.getOrDefault(false)

    private fun birthdays(ctx: Context, from: Int, to: Int): List<Item> = runCatching {
        val color = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.accent_pink_p)
        ctx.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.DISPLAY_NAME, ContactsContract.CommonDataKinds.Event.START_DATE),
            "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = ?",
            arrayOf(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()),
            null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    val date = Birthdays.parse(c.getString(1)) ?: continue
                    Birthdays.between(name, date, from, to).forEach { (d, label) -> add(Item(Kind.BIRTHDAY, label, d, color = color)) }
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyList())
}
