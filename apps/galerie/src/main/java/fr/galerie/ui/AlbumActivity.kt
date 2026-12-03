package fr.galerie.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout

/** Contenu d'un album : la même grille que l'onglet Photos, limitée à un dossier. */
class AlbumActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { id = android.R.id.list }
        setContentView(root)
        fitSystemBars(root)
        if (savedInstanceState == null) {
            val f = GridFragment.create(intent.getLongExtra(EXTRA_BUCKET, GridFragment.ALL), intent.getStringExtra(EXTRA_NAME) ?: "Album", true)
            supportFragmentManager.beginTransaction().add(android.R.id.list, f).commit()
        }
    }

    override fun onResume() {
        super.onResume()
        if (app.library.value == null) app.reload()
    }

    companion object {
        private const val EXTRA_BUCKET = "bucket"
        private const val EXTRA_NAME = "name"

        fun intent(ctx: Context, bucket: Long, name: String) =
            Intent(ctx, AlbumActivity::class.java).putExtra(EXTRA_BUCKET, bucket).putExtra(EXTRA_NAME, name)
    }
}
