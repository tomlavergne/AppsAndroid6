package fr.reglages.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import fr.suite.core.ui.SuiteTheme

/**
 * Lecture seule du thème de la suite (voir core/ui SuiteTheme). Protégé par la permission
 * signature fr.suite.permission.SUITE : seules les apps de la suite le lisent.
 */
class ThemeProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val v = ThemeStore(context!!).values
        return MatrixCursor(arrayOf(SuiteTheme.COL_MODE, SuiteTheme.COL_ACCENT)).apply { addRow(arrayOf<Any>(v.mode, v.accent)) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
