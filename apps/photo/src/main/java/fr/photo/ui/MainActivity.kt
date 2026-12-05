package fr.photo.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.PendingRecording
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.exifinterface.media.ExifInterface
import fr.photo.App
import fr.photo.R
import fr.photo.cam.Media
import fr.photo.cam.QrScan
import fr.photo.data.Flash
import fr.photo.data.Fmt
import fr.photo.data.Qr
import fr.photo.data.Ratio
import fr.photo.data.Timer
import fr.photo.databinding.ActivityMainBinding
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Viseur : photo, vidéo et lecture de QR codes. [CaptureActivity] : la même chose quand une autre app
 * demande une photo ou une vidéo (on la lui rend après « Valider »).
 */
open class MainActivity : AppCompatActivity() {
    enum class Mode { PHOTO, VIDEO, QR }

    /** Prise demandée par une autre app : photo ou vidéo ; null en usage normal. */
    private var request: Mode? = null

    private lateinit var b: ActivityMainBinding
    private val prefs get() = App.instance.prefs
    private val main = Handler(Looper.getMainLooper())
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var mode = Mode.PHOTO
    private var rotation = Surface.ROTATION_0
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val qr = QrScan { text -> runOnUiThread { showQr(text) } }
    private var lastQr: Pair<String, Long>? = null
    private var countdown: CountDownTimer? = null
    private val sound = MediaActionSound()
    private var hasFront = false
    private var hasBack = false
    private var bindToken = 0
    private var askedCamera = false
    private var askedAudio = false
    private var insetTop = 0
    private var insetBottom = 0
    /** Fichier de la prise en attente de « Valider » (prise demandée par une autre app). */
    private var pending: File? = null

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { start() }
    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(this, "Les vidéos seront filmées sans le son.", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        when (intent?.action) {
            MediaStore.ACTION_IMAGE_CAPTURE, MediaStore.ACTION_IMAGE_CAPTURE_SECURE -> { request = Mode.PHOTO; mode = Mode.PHOTO }
            MediaStore.ACTION_VIDEO_CAPTURE -> { request = Mode.VIDEO; mode = Mode.VIDEO }
            MediaStore.INTENT_ACTION_VIDEO_CAMERA -> mode = Mode.VIDEO
        }
        savedInstanceState?.let {
            mode = Mode.entries[it.getInt("mode", mode.ordinal)]
            askedCamera = it.getBoolean("asked_camera")
            askedAudio = it.getBoolean("asked_audio")
        }
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            insetTop = s.top
            insetBottom = s.bottom
            (b.top.layoutParams as FrameLayout.LayoutParams).topMargin = s.top
            b.bottom.setPadding(0, 0, 0, s.bottom + (12 * resources.displayMetrics.density).toInt())
            b.reviewBar.setPadding(b.reviewBar.paddingLeft, b.reviewBar.paddingTop, b.reviewBar.paddingRight, s.bottom + (24 * resources.displayMetrics.density).toInt())
            b.root.post { layoutFrame() }
            insets
        }
        b.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutFrame() }

        b.thumb.clipToOutline = true
        b.thumb.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        b.thumb.setOnClickListener { prefs.lastUri?.let { Media.open(this, Uri.parse(it), prefs.lastVideo) } }
        b.shutter.setOnClickListener { shutter() }
        b.lens.setOnClickListener { switchLens() }
        b.flash.setOnClickListener { prefs.flash = prefs.flash.next(); applyFlash(); showTop() }
        b.timer.setOnClickListener { prefs.timer = Timer.next(prefs.timer); showTop() }
        b.ratio.setOnClickListener { prefs.ratio = prefs.ratio.next(); showTop(); layoutFrame(); bind() }
        b.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        b.modePhoto.setOnClickListener { setMode(Mode.PHOTO) }
        b.modeVideo.setOnClickListener { setMode(Mode.VIDEO) }
        b.modeQr.setOnClickListener { setMode(Mode.QR) }
        b.retake.setOnClickListener { closeReview() }
        b.accept.setOnClickListener { deliver() }
        b.ev.addOnChangeListener { _, v, fromUser ->
            if (!fromUser) return@addOnChangeListener
            camera?.cameraControl?.setExposureCompensationIndex(v.toInt())
            showEvText(v.toInt())
            hideEvLater()
        }
        touch()
        orientation.enable()
        sound.load(MediaActionSound.SHUTTER_CLICK)
        if (request != null) {
            b.modes.visibility = View.GONE
            b.thumb.visibility = View.INVISIBLE
            b.settings.visibility = View.INVISIBLE
        }
        showTop()
        showMode()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("mode", mode.ordinal)
        outState.putBoolean("asked_camera", askedCamera)
        outState.putBoolean("asked_audio", askedAudio)
    }

    override fun onStart() {
        super.onStart()
        start()
        loadThumb()
    }

    override fun onStop() {
        recording?.stop()
        countdown?.cancel(); countdown = null
        b.countdown.visibility = View.GONE
        super.onStop()
    }

    override fun onDestroy() {
        orientation.disable()
        analysisExecutor.shutdown()
        sound.release()
        super.onDestroy()
    }

    // --- Autorisations et démarrage ---

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun needed(): List<String> = buildList {
        add(Manifest.permission.CAMERA)
        if (Media.needsStoragePermission && request == null) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }.filter { !granted(it) }

    private fun start() {
        val missing = needed()
        if (Manifest.permission.CAMERA in missing) {
            if (!askedCamera) { askedCamera = true; permissions.launch(missing.toTypedArray()); return }
            denied("Pour prendre des photos, Photo a besoin de la caméra.")
            return
        }
        if (missing.isNotEmpty() && !askedCamera) { askedCamera = true; permissions.launch(missing.toTypedArray()) }
        b.denied.visibility = View.GONE
        if (provider != null) { bind(); return }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val p = runCatching { future.get() }.getOrNull() ?: run { denied("La caméra ne répond pas."); return@addListener }
            provider = p
            hasBack = runCatching { p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
            hasFront = runCatching { p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
            b.lens.visibility = if (hasBack && hasFront) View.VISIBLE else View.INVISIBLE
            bind()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun denied(text: String) {
        b.denied.visibility = View.VISIBLE
        b.deniedText.text = text
        b.deniedButton.setOnClickListener {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) permissions.launch(needed().toTypedArray())
            else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    // --- Viseur ---

    private val ratio get() = when (mode) { Mode.PHOTO -> prefs.ratio; Mode.VIDEO -> Ratio.R16_9; Mode.QR -> Ratio.R4_3 }

    /** Le viseur prend la largeur et la hauteur du format ; sous la barre du haut s'il y a la place. */
    private fun layoutFrame() {
        val w = b.root.width
        val hRoot = b.root.height
        if (w == 0 || hRoot == 0) return
        val r = ratio
        val h = w * r.h / r.w
        val topBar = b.top.height
        val free = hRoot - insetTop - b.bottom.height
        val top = when {
            topBar + h <= free -> insetTop + topBar
            h <= hRoot - insetTop -> insetTop
            else -> 0
        }
        val lp = b.frame.layoutParams as FrameLayout.LayoutParams
        if (lp.height != h || lp.topMargin != top) {
            lp.height = h
            lp.topMargin = top
            b.frame.layoutParams = lp
            bind()
        }
        // Barres posées sur l'image : voile sombre pour rester lisibles.
        val over = top + h > hRoot - b.bottom.height
        b.bottom.setBackgroundColor(if (over) 0x66000000 else 0)
        b.top.setBackgroundColor(if (top < insetTop + topBar) 0x66000000 else 0)
    }

    private fun selector(r: Ratio) = ResolutionSelector.Builder()
        .setAspectRatioStrategy(if (r == Ratio.R16_9) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .build()

    /** (Re)branche la caméra une fois le viseur mis en page (le cadrage en dépend). */
    private fun bind() {
        if (provider == null || !granted(Manifest.permission.CAMERA) || recording != null) return
        val token = ++bindToken
        b.preview.post { if (token == bindToken && !isFinishing) doBind() }
    }

    private fun doBind() {
        val p = provider ?: return
        val front = (prefs.front && hasFront) || !hasBack
        val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val r = ratio
        val preview = Preview.Builder().setResolutionSelector(selector(r)).build()
        preview.surfaceProvider = b.preview.surfaceProvider
        val group = UseCaseGroup.Builder().addUseCase(preview)
        imageCapture = null
        videoCapture = null
        when (mode) {
            Mode.PHOTO -> {
                val ic = ImageCapture.Builder()
                    .setCaptureMode(if (prefs.maxQuality) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(if (prefs.maxQuality) 95 else 85)
                    .setFlashMode(flashMode())
                    .setResolutionSelector(selector(r))
                    .setTargetRotation(rotation)
                    .build()
                imageCapture = ic
                group.addUseCase(ic)
                // La photo garde exactement le cadre vu dans le viseur (carré compris).
                b.preview.viewPort?.let { group.setViewPort(it) }
            }
            Mode.VIDEO -> {
                val q = when (prefs.videoHeight) { 720 -> Quality.HD; 1080 -> Quality.FHD; else -> Quality.HIGHEST }
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(q)))
                    .build()
                val vc = VideoCapture.Builder(recorder).setTargetRotation(rotation).build()
                videoCapture = vc
                group.addUseCase(vc)
            }
            Mode.QR -> {
                val a = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                a.setAnalyzer(analysisExecutor, qr)
                qr.paused = false
                group.addUseCase(a)
            }
        }
        p.unbindAll()
        camera = runCatching { p.bindToLifecycle(this, sel, group.build()) }
            .onFailure { Toast.makeText(this, "Caméra indisponible", Toast.LENGTH_SHORT).show() }
            .getOrNull()
        b.evBox.visibility = View.INVISIBLE
        applyFlash()
        val flashUnit = camera?.cameraInfo?.hasFlashUnit() == true
        b.flash.visibility = if (flashUnit && mode != Mode.QR) View.VISIBLE else View.INVISIBLE
    }

    private fun flashMode() = when (prefs.flash) {
        Flash.AUTO -> ImageCapture.FLASH_MODE_AUTO
        Flash.ON -> ImageCapture.FLASH_MODE_ON
        Flash.OFF -> ImageCapture.FLASH_MODE_OFF
    }

    /** Photo : flash au déclenchement ; vidéo : lampe allumée en continu si « oui ». */
    private fun applyFlash() {
        imageCapture?.flashMode = flashMode()
        camera?.cameraControl?.enableTorch(mode == Mode.VIDEO && prefs.flash == Flash.ON)
    }

    private fun showTop() {
        val f = prefs.flash
        val video = mode == Mode.VIDEO
        b.flash.setIconResource(
            when {
                video && f == Flash.ON -> R.drawable.ic_flash_on
                video -> R.drawable.ic_flash_off
                f == Flash.AUTO -> R.drawable.ic_flash_auto
                f == Flash.ON -> R.drawable.ic_flash_on
                else -> R.drawable.ic_flash_off
            },
        )
        b.flash.contentDescription = when {
            video -> if (f == Flash.ON) "Lampe allumée" else "Lampe éteinte"
            else -> when (f) { Flash.AUTO -> "Flash automatique"; Flash.ON -> "Flash activé"; Flash.OFF -> "Flash désactivé" }
        }
        val t = prefs.timer
        b.timer.setIconResource(if (t == 0) R.drawable.ic_timer_off else R.drawable.ic_timer)
        b.timer.text = if (t == 0) "" else t.toString()
        b.timer.contentDescription = if (t == 0) "Minuteur désactivé" else "Minuteur : $t secondes"
        b.timer.visibility = if (mode == Mode.PHOTO) View.VISIBLE else View.INVISIBLE
        b.ratio.text = prefs.ratio.label
        b.ratio.contentDescription = "Format : ${prefs.ratio.label}"
        b.ratio.visibility = if (mode == Mode.PHOTO) View.VISIBLE else View.INVISIBLE
    }

    private fun setMode(m: Mode) {
        if (m == mode || recording != null) return
        countdown?.cancel(); countdown = null; b.countdown.visibility = View.GONE
        mode = m
        if (m == Mode.VIDEO && !granted(Manifest.permission.RECORD_AUDIO) && !askedAudio) {
            askedAudio = true
            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        showMode()
        showTop()
        layoutFrame()
        bind()
    }

    private fun showMode() {
        for ((v, m) in listOf(b.modePhoto to Mode.PHOTO, b.modeVideo to Mode.VIDEO, b.modeQr to Mode.QR)) {
            val on = m == mode
            v.alpha = if (on) 1f else 0.6f
            v.setTypeface(null, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            v.isSelected = on
        }
        b.shutter.look = when (mode) {
            Mode.PHOTO -> ShutterView.Look.PHOTO
            Mode.VIDEO -> if (recording != null) ShutterView.Look.RECORDING else ShutterView.Look.VIDEO
            Mode.QR -> ShutterView.Look.QR
        }
        b.overlay.qrFrame = mode == Mode.QR
    }

    private fun switchLens() {
        if (recording != null || !hasFront || !hasBack) return
        prefs.front = !prefs.front
        b.lens.animate().rotationBy(180f).setDuration(250).start()
        bind()
    }

    // --- Gestes : toucher pour la mise au point, pincer pour zoomer ---

    @SuppressLint("ClickableViewAccessibility") // performClick appelé au relâché
    private fun touch() {
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val cam = camera ?: return false
                val z = cam.cameraInfo.zoomState.value ?: return false
                val ratio = (z.zoomRatio * d.scaleFactor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
                cam.cameraControl.setZoomRatio(ratio)
                showZoom(ratio)
                return true
            }
        })
        val tap = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean { focus(e.x, e.y); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val cam = camera ?: return false
                val z = cam.cameraInfo.zoomState.value ?: return false
                val target = if (z.zoomRatio > z.minZoomRatio + 0.05f) z.minZoomRatio else minOf(2f, z.maxZoomRatio)
                cam.cameraControl.setZoomRatio(target)
                showZoom(target)
                return true
            }
        })
        b.overlay.setOnTouchListener { v, e ->
            scale.onTouchEvent(e)
            if (!scale.isInProgress) tap.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
            true
        }
    }

    private fun focus(x: Float, y: Float) {
        val cam = camera ?: return
        val point = b.preview.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(5, TimeUnit.SECONDS)
            .build()
        runCatching { cam.cameraControl.startFocusAndMetering(action) }
        b.overlay.focusAt(x, y)
        showEv()
    }

    private val hideZoom = Runnable { b.zoom.visibility = View.GONE }

    private fun showZoom(ratio: Float) {
        b.zoom.text = Fmt.zoom(ratio)
        b.zoom.visibility = View.VISIBLE
        main.removeCallbacks(hideZoom)
        main.postDelayed(hideZoom, 1500)
    }

    // --- Exposition ---

    private val hideEv = Runnable { b.evBox.visibility = View.INVISIBLE }
    private fun hideEvLater() { main.removeCallbacks(hideEv); main.postDelayed(hideEv, 4000) }

    private fun showEv() {
        val state = camera?.cameraInfo?.exposureState ?: return
        if (!state.isExposureCompensationSupported || mode == Mode.QR) return
        val range = state.exposureCompensationRange
        if (range.lower >= range.upper) return
        b.ev.valueFrom = range.lower.toFloat()
        b.ev.valueTo = range.upper.toFloat()
        b.ev.stepSize = 1f
        b.ev.value = state.exposureCompensationIndex.coerceIn(range.lower, range.upper).toFloat()
        showEvText(state.exposureCompensationIndex)
        b.evBox.visibility = View.VISIBLE
        hideEvLater()
    }

    private fun showEvText(index: Int) {
        val step = camera?.cameraInfo?.exposureState?.exposureCompensationStep?.toFloat() ?: 0f
        b.evText.text = Fmt.ev(index * step)
    }

    // --- Orientation : les icônes tournent, les photos sont bien orientées ---

    private val orientation by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) {
                if (deg == ORIENTATION_UNKNOWN) return
                val r = when (deg) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                if (r == rotation) return
                rotation = r
                imageCapture?.targetRotation = r
                if (recording == null) videoCapture?.targetRotation = r
                val angle = when (r) { Surface.ROTATION_90 -> 90f; Surface.ROTATION_180 -> 180f; Surface.ROTATION_270 -> -90f; else -> 0f }
                for (v in listOf(b.flash, b.timer, b.ratio, b.settings, b.thumb, b.countdown, b.zoom)) {
                    v.animate().rotation(angle).setDuration(200).start()
                }
            }
        }
    }

    // --- Déclenchement ---

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val volume = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if ((volume && prefs.volumeKeys) || keyCode == KeyEvent.KEYCODE_CAMERA) {
            if (event.repeatCount == 0 && !b.review.isVisible && camera != null) shutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val volume = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if ((volume && prefs.volumeKeys) || keyCode == KeyEvent.KEYCODE_CAMERA) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun shutter() {
        when (mode) {
            Mode.PHOTO -> {
                countdown?.let { it.cancel(); countdown = null; b.countdown.visibility = View.GONE; return }
                val t = prefs.timer
                if (t == 0) takePhoto() else startCountdown(t)
            }
            Mode.VIDEO -> if (recording != null) recording?.stop() else startVideo()
            Mode.QR -> { qr.paused = false; lastQr = null }
        }
    }

    private fun startCountdown(seconds: Int) {
        b.countdown.visibility = View.VISIBLE
        countdown = object : CountDownTimer(seconds * 1000L, 1000L) {
            override fun onTick(left: Long) { b.countdown.text = ((left + 999) / 1000).toString() }
            override fun onFinish() {
                countdown = null
                b.countdown.visibility = View.GONE
                takePhoto()
            }
        }.start()
    }

    private fun playSound(kind: Int) {
        val forced = Build.VERSION.SDK_INT >= 33 && MediaActionSound.mustPlayShutterSound()
        if (prefs.sound || forced) sound.play(kind)
    }

    private fun blink() {
        b.blink.alpha = 0.8f
        b.blink.animate().alpha(0f).setDuration(220).start()
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        ic.targetRotation = rotation
        playSound(MediaActionSound.SHUTTER_CLICK)
        blink()
        val executor = ContextCompat.getMainExecutor(this)
        if (request != null) {
            val f = File(cacheDir, "capture.jpg")
            ic.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), executor, saved { review(f, false) })
            return
        }
        val now = System.currentTimeMillis()
        val file = Media.photoFile(now)
        ic.takePicture(Media.photoOutput(this, now, file), executor, saved { result ->
            if (file != null) Media.scan(this, file, "image/jpeg") { uri -> runOnUiThread { remember(uri, false) } }
            else remember(result.savedUri, false)
        })
    }

    private fun saved(done: (ImageCapture.OutputFileResults) -> Unit) = object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(r: ImageCapture.OutputFileResults) = done(r)
        override fun onError(e: ImageCaptureException) {
            Toast.makeText(this@MainActivity, "Photo non enregistrée (${e.message ?: "erreur de la caméra"})", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("MissingPermission") // micro vérifié juste avant
    private fun startVideo() {
        val vc = videoCapture ?: return
        vc.targetRotation = rotation
        val now = System.currentTimeMillis()
        val file = if (request != null) File(cacheDir, "capture.mp4") else Media.videoFile(now)
        val pendingRec: PendingRecording = if (request != null) {
            val o = FileOutputOptions.Builder(file!!)
            val seconds = intent.getIntExtra(MediaStore.EXTRA_DURATION_LIMIT, 0)
            if (seconds > 0) o.setDurationLimitMillis(seconds * 1000L)
            val bytes = intent.getLongExtra(MediaStore.EXTRA_SIZE_LIMIT, 0L)
            if (bytes > 0) o.setFileSizeLimit(bytes)
            vc.output.prepareRecording(this, o.build())
        } else when (val out = Media.videoOutput(this, now, file)) {
            is FileOutputOptions -> vc.output.prepareRecording(this, out)
            is MediaStoreOutputOptions -> vc.output.prepareRecording(this, out)
            else -> return
        }
        val withAudio = if (granted(Manifest.permission.RECORD_AUDIO)) pendingRec.withAudioEnabled() else pendingRec
        playSound(MediaActionSound.START_VIDEO_RECORDING)
        recording = withAudio.start(ContextCompat.getMainExecutor(this)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> recordingUi(true)
                is VideoRecordEvent.Status -> b.recTime.text = "● " + Fmt.duration(TimeUnit.NANOSECONDS.toMillis(ev.recordingStats.recordedDurationNanos))
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordingUi(false)
                    playSound(MediaActionSound.STOP_VIDEO_RECORDING)
                    val ok = !ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
                        ev.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                    if (!ok) {
                        Toast.makeText(this, "Vidéo non enregistrée", Toast.LENGTH_LONG).show()
                        bind()
                        return@start
                    }
                    when {
                        request != null -> review(file!!, true)
                        file != null -> Media.scan(this, file, "video/mp4") { uri -> runOnUiThread { remember(uri, true) } }
                        else -> remember(ev.outputResults.outputUri, true)
                    }
                    bind()
                }
            }
        }
    }

    private fun recordingUi(on: Boolean) {
        b.recTime.visibility = if (on) View.VISIBLE else View.GONE
        if (on) b.recTime.text = "● 0:00"
        b.modes.visibility = if (on || request != null) View.INVISIBLE else View.VISIBLE
        b.lens.visibility = if (on || !(hasFront && hasBack)) View.INVISIBLE else View.VISIBLE
        b.settings.visibility = if (on || request != null) View.INVISIBLE else View.VISIBLE
        b.thumb.visibility = if (on || request != null) View.INVISIBLE else View.VISIBLE
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showMode()
    }

    // --- Vignette vers la Galerie ---

    private fun remember(uri: Uri?, video: Boolean) {
        if (uri == null) return
        prefs.lastUri = uri.toString()
        prefs.lastVideo = video
        loadThumb()
    }

    private fun loadThumb() {
        if (request != null) return
        val s = prefs.lastUri ?: run { b.thumb.setImageDrawable(null); return }
        val video = prefs.lastVideo
        val px = (52 * resources.displayMetrics.density).toInt()
        Thread {
            val uri = Uri.parse(s)
            val bmp = if (Media.exists(this, uri)) Media.thumbnail(this, uri, video, px) else null
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                b.thumb.setImageBitmap(bmp)
                if (bmp == null) prefs.lastUri = null
            }
        }.start()
    }

    // --- QR codes ---

    private fun showQr(text: String) {
        val now = System.currentTimeMillis()
        val last = lastQr
        // Le même code encore dans le viseur juste après avoir fermé sa fiche : on l'ignore.
        if (last != null && last.first == text && now - last.second < 4000) { qr.paused = false; return }
        lastQr = text to now
        b.root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        QrSheet.show(this, Qr.parse(text)) {
            lastQr = text to System.currentTimeMillis()
            qr.paused = false
        }
    }

    // --- Prise demandée par une autre app ---

    private fun review(file: File, video: Boolean) {
        pending = file
        val metrics = resources.displayMetrics
        val bmp: Bitmap? = if (video) {
            Media.frame(file)
        } else runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxOf(metrics.widthPixels, metrics.heightPixels)) sample *= 2
            val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            Media.rotate(raw, ExifInterface(file.path).rotationDegrees)
        }.getOrNull()
        b.reviewImage.setImageBitmap(bmp)
        b.review.visibility = View.VISIBLE
    }

    private fun closeReview() {
        b.review.visibility = View.GONE
        b.reviewImage.setImageDrawable(null)
        pending?.delete()
        pending = null
    }

    /** Rend la prise à l'app qui l'a demandée : dans le fichier qu'elle a fourni, ou en vignette / dans la Galerie. */
    private fun deliver() {
        val file = pending ?: return
        val video = request == Mode.VIDEO
        val out = IntentCompat.getParcelableExtra(intent, MediaStore.EXTRA_OUTPUT, Uri::class.java)
        if (out != null) {
            val ok = runCatching {
                contentResolver.openOutputStream(out, "w")!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            }.isSuccess
            if (!ok) { Toast.makeText(this, "Impossible d'enregistrer à l'endroit demandé", Toast.LENGTH_LONG).show(); return }
            setResult(RESULT_OK, Intent().setData(out).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            file.delete()
            finish()
            return
        }
        if (!video) {
            // Sans fichier fourni : une vignette dans la réponse, comme le veut Android.
            val small = runCatching {
                val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 4 })
                Media.scale(Media.rotate(raw, ExifInterface(file.path).rotationDegrees), 480)
            }.getOrNull()
            setResult(RESULT_OK, Intent("inline-data").putExtra("data", small))
            file.delete()
            finish()
            return
        }
        // Vidéo sans fichier fourni : elle va dans la Galerie, et on rend son adresse.
        Thread {
            val now = System.currentTimeMillis()
            val uri: Uri? = runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, Fmt.name("VID", now, "mp4"))
                        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
                    }
                    val u = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
                    contentResolver.openOutputStream(u)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
                    u
                } else {
                    val dest = Media.videoFile(now)!!
                    file.copyTo(dest, overwrite = true)
                    Uri.fromFile(dest)
                }
            }.getOrNull()
            runOnUiThread {
                if (uri == null) { Toast.makeText(this, "Vidéo non enregistrée", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                setResult(RESULT_OK, Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                file.delete()
                finish()
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        // Réglages peut-être changés (qualité, format) : on rebranche.
        showTop()
        if (provider != null && b.review.visibility != View.VISIBLE) bind()
    }
}

/** Prise de photo ou de vidéo demandée par une autre app (Messages, Contacts…) : le résultat lui est rendu. */
class CaptureActivity : MainActivity()
