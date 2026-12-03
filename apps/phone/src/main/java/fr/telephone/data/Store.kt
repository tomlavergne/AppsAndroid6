package fr.telephone.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Base de l'app (`telephone.db`) : seulement les numéros bloqués sous Android 6, où la liste
 * du système n'existe pas encore. Méthodes bloquantes.
 */
class Store(ctx: Context) {
    private val db = Db(ctx).writableDatabase

    fun blockedLocal(): List<String> =
        db.rawQuery("SELECT number FROM blocked ORDER BY number", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    fun blockLocal(number: String) {
        db.insertWithOnConflict("blocked", null, ContentValues().apply { put("number", Phone.normalize(number)) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun unblockLocal(number: String) {
        db.delete("blocked", "number=?", arrayOf(number))
    }

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "telephone.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE blocked (number TEXT PRIMARY KEY)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }
}
