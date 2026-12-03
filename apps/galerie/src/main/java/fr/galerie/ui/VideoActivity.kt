package fr.galerie.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Lecture d'une vidéo avec le lecteur d'Android ; s'ouvre aussi depuis les autres apps. */
class VideoActivity : BaseActivity() {
    private lateinit var video: VideoView
    private var position = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: return finish()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        video = VideoView(this)
        root.addView(video, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
        val controls = MediaController(this)
        controls.setAnchorView(video)
        video.setMediaController(controls)
        video.setOnErrorListener { _, _, _ -> snack("Vidéo illisible"); true }
        video.setOnPreparedListener { video.seekTo(position); video.start(); controls.show(2500) }
        video.setOnCompletionListener { controls.show(0) }
        position = savedInstanceState?.getInt("position") ?: 0
        video.setVideoURI(uri)
    }

    override fun onPause() {
        super.onPause()
        if (::video.isInitialized) {
            position = video.currentPosition
            video.pause()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("position", position)
    }

    companion object {
        fun intent(ctx: Context, uri: Uri) = Intent(ctx, VideoActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
