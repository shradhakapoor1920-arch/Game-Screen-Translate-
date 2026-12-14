package com.personal.gametranslator

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TranslatorService : Service() {

    private val ocrHelper=OcrHelper()
    private var idle=0
    private var retryAfter=0L
    private var cacheVersion=0
    companion object {
        var running=false
            private set
        private var version=0
        fun clearCache(){version++; active?.translationCache?.clear()}
        private var active:TranslatorService?=null
        const val ACTION_STOP_SERVICE = "com.personal.gametranslator.ACTION_STOP"
    }

    private data class CachedTranslation(
        val formattedText: CharSequence,
        val engineLabel: String
    )

    private data class HistoryEntry(
        val speaker: String?,
        val original: String,
        val translated: String,
        val engineLabel: String
    )

    private lateinit var windowManager: WindowManager
    private var controlsView: View? = null
    private var subtitleView: View? = null
    private var historyView: View? = null
    private var readerView: View? = null
    private var scanZoneView: View? = null

    private var controlsParams: WindowManager.LayoutParams? = null
    private var subtitleParams: WindowManager.LayoutParams? = null
    private var historyParams: WindowManager.LayoutParams? = null
    private var readerParams: WindowManager.LayoutParams? = null
    private var scanZoneParams: WindowManager.LayoutParams? = null

    private var tvTranslatedText: TextView? = null
    private var tvEngineBadge: TextView? = null
    private var subtitleScroll: ScrollView? = null
    private var subtitleContainer: FrameLayout? = null
    private var glassHighlight: View? = null
    private var btnResizeHandle: TextView? = null

    private var btnTranslateBubble: TextView? = null
    private var btnToggleLock: TextView? = null
    private var btnReader: TextView? = null
    private var btnTogglePause: TextView? = null
    private var btnHistory: TextView? = null
    private var btnMoreControls: TextView? = null
    private var extraControlsShown = false

    private var tvHistoryContent: TextView? = null
    private var tvReaderContent: TextView? = null
    private var tvReaderBadge: TextView? = null
    private var readerScroll: ScrollView? = null
    private var readerFontSizeSp = 15f

    private var scanZoneContainer: FrameLayout? = null
    private var btnScanResizeHandle: TextView? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var lastFrameBitmap: Bitmap? = null

    private var screenWidth = 1080
    private var screenHeight = 1920
    private var screenDensity = 320

    private var isLocked = true
    private var isAutoWatch = true
    private var isPaused = false
    private var lastOcrKey = ""
    private var pendingOcrKey = ""
    private var currentFormattedText: CharSequence = ""
    private var currentEngineBadge: String = "⚡G4"

    private val translationCache = LinkedHashMap<String, CachedTranslation>(150)
    private val recentContext = ArrayDeque<ContextTurn>(6)
    private val dialogueHistory = ArrayDeque<HistoryEntry>(25)
    private val autoLearnedNames = LinkedHashSet<String>()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var autoWatchJob: Job? = null
    private var isTranslating = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            super.onStop()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        active=this
        running=true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        loadPersistedLearnedNames()
        createNotificationChannel()
        try {
            startAsForeground()
            updateDisplayMetrics()
            setupOverlays()
            clampOverlaysToScreen()
        } catch (_:RuntimeException) {
            Toast.makeText(this,"Check overlay and capture permissions",Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("DATA", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("DATA")
        }

        if (resultCode == Activity.RESULT_OK && data != null && mediaProjection == null) {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            try {
                mediaProjection = checkNotNull(manager.getMediaProjection(resultCode, data))
                mediaProjection?.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
                setupVirtualDisplay()
            } catch (_:RuntimeException){
                Toast.makeText(this,"Screen capture ended. Start a new session.",Toast.LENGTH_LONG).show()
                stopSelf()
                return START_NOT_STICKY
            }
            isAutoWatch=!getSharedPreferences("translator_prefs",0).getBoolean("manual",false)
            btnTranslateBubble?.text=if(isAutoWatch)"AUTO" else "TAP"
            if(isAutoWatch)startAutoWatch()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplayMetrics()
        resizeVirtualDisplay()
        clampOverlaysToScreen()
        lastOcrKey = ""
        pendingOcrKey = ""
    }

    private fun clampOverlaysToScreen() {
        listOf(readerView to readerParams, historyView to historyParams).forEachIndexed { i,(v,p)->
            if(p!=null && v!=null){
                p.width=(screenWidth*0.92f).toInt()
                p.height=(screenHeight*(if(i==0)0.72f else 0.56f)).toInt()
                windowManager.updateViewLayout(v,p)
            }
        }
        scanZoneParams?.let { p->
            p.width=p.width.coerceAtMost(screenWidth)
            p.height=p.height.coerceAtMost(screenHeight)
            p.x=p.x.coerceIn(0,screenWidth-p.width)
            p.y=p.y.coerceIn(0,screenHeight-p.height)
            scanZoneView?.let {windowManager.updateViewLayout(it,p)}
        }
        controlsParams?.let { p ->
            p.x = p.x.coerceIn(0, (screenWidth - (50*resources.displayMetrics.density).toInt()).coerceAtLeast(0))
            p.y = p.y.coerceIn(0, (screenHeight - (205*resources.displayMetrics.density).toInt()).coerceAtLeast(0))
            controlsView?.let { windowManager.updateViewLayout(it, p) }
        }
        subtitleParams?.let { p ->
            p.width = p.width.coerceAtMost(screenWidth)
            p.height = p.height.coerceAtMost(screenHeight)
            p.x = p.x.coerceIn(0, (screenWidth - p.width).coerceAtLeast(0))
            p.y = p.y.coerceIn(0, (screenHeight - p.height).coerceAtLeast(0))
            subtitleView?.let { windowManager.updateViewLayout(it, p) }
        }
    }

    private fun loadPersistedLearnedNames() {
        val prefs = getSharedPreferences("translator_prefs", Context.MODE_PRIVATE)
        val saved = prefs.getString("learned_names", "") ?: ""
        saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            autoLearnedNames.add(it)
        }
    }

    private fun saveLearnedName(name: String) {
        if (autoLearnedNames.size<40 && autoLearnedNames.add(name)) {
            val prefs = getSharedPreferences("translator_prefs", Context.MODE_PRIVATE)
            prefs.edit().putString("learned_names", autoLearnedNames.take(40).joinToString(",")).apply()
        }
    }

    private fun updateDisplayMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
            screenDensity = resources.configuration.densityDpi
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
            screenDensity = metrics.densityDpi
        }
    }

    private fun setupVirtualDisplay() {
        imageReader?.close()
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "GameScreenCapture",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    private fun resizeVirtualDisplay() {
        if (virtualDisplay == null) return
        val newReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay?.surface = newReader.surface
        virtualDisplay?.resize(screenWidth, screenHeight, screenDensity)
        imageReader?.close()
        imageReader = newReader
    }

    private fun isScrollableMode(prefs: android.content.SharedPreferences): Boolean {
        return prefs.getBoolean("novel_mode", false) || prefs.getBoolean("scrollable_box", false)
    }

    private fun touchAlpha(prefs:android.content.SharedPreferences):Float =
        if(Build.VERSION.SDK_INT>=31 && isLocked && !isScrollableMode(prefs))
            minOf(0.75f,getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch)
        else 1f

    private fun buildSubtitleFlags(prefs: android.content.SharedPreferences): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isScrollableMode(prefs)) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        if (isLocked && !isScrollableMode(prefs)) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun setupOverlays() {
        val inflater = LayoutInflater.from(this)
        val prefs = getSharedPreferences("translator_prefs", Context.MODE_PRIVATE)
        readerFontSizeSp = prefs.getInt("font_size", 16).coerceAtLeast(15).toFloat()

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // 1. Subtitle Overlay
        subtitleView = inflater.inflate(R.layout.overlay_subtitle, null)
        tvTranslatedText = subtitleView?.findViewById(R.id.tvTranslatedText)
        tvEngineBadge = subtitleView?.findViewById(R.id.tvEngineBadge)
        subtitleScroll = subtitleView?.findViewById(R.id.subtitleScroll)
        subtitleContainer = subtitleView?.findViewById(R.id.subtitleContainer)
        glassHighlight = subtitleView?.findViewById(R.id.glassHighlight)
        btnResizeHandle = subtitleView?.findViewById(R.id.btnResizeHandle)

        val defaultWidth = (screenWidth * 0.88f).toInt().coerceAtLeast(300)
        val defaultHeight = (130 * resources.displayMetrics.density).toInt()

        subtitleParams = WindowManager.LayoutParams(
            prefs.getInt("sub_w", defaultWidth),
            prefs.getInt("sub_h", defaultHeight),
            overlayType,
            buildSubtitleFlags(prefs),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha=touchAlpha(prefs)
            x = prefs.getInt("sub_x", (screenWidth * 0.06f).toInt())
            y = prefs.getInt("sub_y", 24)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = 24
            }
        }

        subtitleView?.visibility = View.GONE
        windowManager.addView(subtitleView, subtitleParams)
        applyGlassTheme(isEditing = false)
        setupSubtitleTouch(prefs)

        // 2. Scan Zone Overlay
        scanZoneView = inflater.inflate(R.layout.overlay_scanzone, null)
        scanZoneContainer = scanZoneView?.findViewById(R.id.scanZoneContainer)
        btnScanResizeHandle = scanZoneView?.findViewById(R.id.btnScanResizeHandle)
        scanZoneContainer?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.argb(28, 16, 185, 129))
            setStroke((2 * resources.displayMetrics.density).toInt().coerceAtLeast(2), Color.parseColor("#34D399"), 14f, 10f)
            cornerRadius = 12f * resources.displayMetrics.density
        }

        val defaultScanW = (screenWidth * 0.88f).toInt().coerceAtLeast(300)
        val defaultScanH = (screenHeight * 0.45f).toInt().coerceAtLeast(220)
        scanZoneParams = WindowManager.LayoutParams(
            prefs.getInt("scan_w", defaultScanW),
            prefs.getInt("scan_h", defaultScanH),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("scan_x", (screenWidth * 0.06f).toInt())
            y = prefs.getInt("scan_y", (screenHeight * 0.42f).toInt())
        }
        scanZoneView?.visibility = View.GONE
        windowManager.addView(scanZoneView, scanZoneParams)
        setupScanZoneTouch(prefs)

        // 3. Reader View Popup Overlay
        readerView = inflater.inflate(R.layout.overlay_reader, null)
        tvReaderContent = readerView?.findViewById(R.id.tvReaderContent)
        tvReaderBadge = readerView?.findViewById(R.id.tvReaderBadge)
        readerScroll = readerView?.findViewById(R.id.readerScroll)
        readerView?.findViewById<TextView>(R.id.btnCloseReader)?.setOnClickListener {
            readerView?.visibility = View.GONE
        }
        readerView?.findViewById<TextView>(R.id.btnReaderFontDown)?.setOnClickListener {
            readerFontSizeSp = (readerFontSizeSp - 1f).coerceAtLeast(12f)
            tvReaderContent?.textSize = readerFontSizeSp
        }
        readerView?.findViewById<TextView>(R.id.btnReaderFontUp)?.setOnClickListener {
            readerFontSizeSp = (readerFontSizeSp + 1f).coerceAtMost(24f)
            tvReaderContent?.textSize = readerFontSizeSp
        }
        readerView?.findViewById<TextView>(R.id.btnCopyReader)?.setOnClickListener {
            val text = currentFormattedText.toString().trim()
            if (text.isNotEmpty()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("TranslatedText", text))
                Toast.makeText(this, "Copied!", Toast.LENGTH_SHORT).show()
            }
        }
        readerParams = WindowManager.LayoutParams(
            (screenWidth * 0.92f).toInt().coerceAtLeast(320),
            (screenHeight * 0.72f).toInt().coerceAtLeast(360),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        readerView?.visibility = View.GONE
        windowManager.addView(readerView, readerParams)

        // 4. History Popup Overlay
        historyView = inflater.inflate(R.layout.overlay_history, null)
        tvHistoryContent = historyView?.findViewById(R.id.tvHistoryContent)
        historyView?.findViewById<TextView>(R.id.btnCloseHistory)?.setOnClickListener {
            historyView?.visibility = View.GONE
        }
        historyView?.findViewById<TextView>(R.id.btnClearHistory)?.setOnClickListener {
            dialogueHistory.clear()
            renderHistoryPopup()
        }
        historyParams = WindowManager.LayoutParams(
            (screenWidth * 0.90f).toInt().coerceAtLeast(320),
            (screenHeight * 0.56f).toInt().coerceAtLeast(300),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        historyView?.visibility = View.GONE
        windowManager.addView(historyView, historyParams)

        // 5. Floating Controls Pill
        controlsView = inflater.inflate(R.layout.overlay_controls, null)
        btnTranslateBubble = controlsView?.findViewById(R.id.btnTranslateBubble)
        btnToggleLock = controlsView?.findViewById(R.id.btnToggleLock)
        btnReader = controlsView?.findViewById(R.id.btnReader)
        btnTogglePause = controlsView?.findViewById(R.id.btnTogglePause)
        btnHistory = controlsView?.findViewById(R.id.btnHistory)
        btnMoreControls = controlsView?.findViewById(R.id.btnMoreControls)

        controlsParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("ctrl_x", 20)
            y = prefs.getInt("ctrl_y", 220)
        }

        windowManager.addView(controlsView, controlsParams)
        setupControlsTouch(prefs)
    }

    private fun applyGlassTheme(isEditing: Boolean) {
        val prefs = getSharedPreferences("translator_prefs", Context.MODE_PRIVATE)
        val theme = prefs.getString("glass_theme", GlassStyleHelper.THEME_DARK) ?: GlassStyleHelper.THEME_DARK
        val opacity = prefs.getInt("glass_opacity", 75)
        val textColor = prefs.getString("text_color", "#FFFFFF") ?: "#FFFFFF"
        val fontSize = prefs.getInt("font_size", 16).toFloat()
        val enableShadow = prefs.getBoolean("text_shadow", true)
        val density = resources.displayMetrics.density

        subtitleContainer?.background = GlassStyleHelper.buildGlassBackground(theme, opacity, isEditing, density)
        glassHighlight?.background = GlassStyleHelper.buildTopHighlight(theme, density)
        tvTranslatedText?.let {
            GlassStyleHelper.applyTextStyling(it, textColor, fontSize, enableShadow)
        }
    }

    private fun setupSubtitleTouch(prefs: android.content.SharedPreferences) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        subtitleScroll?.setOnTouchListener { _, event ->
            if (isLocked) return@setOnTouchListener false
            val params = subtitleParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(subtitleView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    clampOverlaysToScreen()
                    prefs.edit().putInt("sub_x", params.x).putInt("sub_y", params.y).apply()
                    true
                }
                else -> false
            }
        }

        var initialW = 0
        var initialH = 0
        var resizeTouchX = 0f
        var resizeTouchY = 0f

        btnResizeHandle?.setOnTouchListener { _, event ->
            if (isLocked) return@setOnTouchListener false
            val params = subtitleParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialW = params.width
                    initialH = params.height
                    resizeTouchX = event.rawX
                    resizeTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minW = (180 * resources.displayMetrics.density).toInt()
                    val minH = (60 * resources.displayMetrics.density).toInt()
                    params.width = (initialW + (event.rawX - resizeTouchX).toInt()).coerceAtLeast(minW)
                    params.height = (initialH + (event.rawY - resizeTouchY).toInt()).coerceAtLeast(minH)
                    windowManager.updateViewLayout(subtitleView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    clampOverlaysToScreen()
                    prefs.edit().putInt("sub_w", params.width).putInt("sub_h", params.height).apply()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupScanZoneTouch(prefs: android.content.SharedPreferences) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        scanZoneContainer?.setOnTouchListener { _, event ->
            if (isLocked) return@setOnTouchListener false
            val params = scanZoneParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(scanZoneView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    clampOverlaysToScreen()
                    prefs.edit().putInt("scan_x", params.x).putInt("scan_y", params.y).apply()
                    true
                }
                else -> false
            }
        }

        var initialW = 0
        var initialH = 0
        var resizeTouchX = 0f
        var resizeTouchY = 0f

        btnScanResizeHandle?.setOnTouchListener { _, event ->
            if (isLocked) return@setOnTouchListener false
            val params = scanZoneParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialW = params.width
                    initialH = params.height
                    resizeTouchX = event.rawX
                    resizeTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minW = (180 * resources.displayMetrics.density).toInt()
                    val minH = (80 * resources.displayMetrics.density).toInt()
                    params.width = (initialW + (event.rawX - resizeTouchX).toInt()).coerceAtLeast(minW)
                    params.height = (initialH + (event.rawY - resizeTouchY).toInt()).coerceAtLeast(minH)
                    windowManager.updateViewLayout(scanZoneView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    clampOverlaysToScreen()
                    prefs.edit().putInt("scan_w", params.width).putInt("scan_h", params.height).apply()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupControlsTouch(prefs: android.content.SharedPreferences) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        btnTranslateBubble?.setOnTouchListener { _, event ->
            val params = controlsParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                        isDragging = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        windowManager.updateViewLayout(controlsView, params)
                    }
                    isDragging
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        clampOverlaysToScreen()
                        prefs.edit().putInt("ctrl_x", params.x).putInt("ctrl_y", params.y).apply()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        btnTranslateBubble?.setOnClickListener {
            if (isPaused) {
                isPaused = false
                btnTogglePause?.text = "👁️"
            }
            lastOcrKey = ""
            serviceScope.launch {
                captureAndTranslate(force=true)
                if(isAutoWatch && !isPaused && autoWatchJob?.isActive!=true)startAutoWatch()
            }
        }

        btnTranslateBubble?.setOnLongClickListener {
            isAutoWatch = !isAutoWatch
            btnTranslateBubble?.text = if (isAutoWatch) "AUTO" else "TAP"
            if (isAutoWatch && !isPaused) startAutoWatch() else autoWatchJob?.cancel()
            true
        }

        btnToggleLock?.setOnClickListener {
            isLocked = !isLocked
            btnToggleLock?.text = if (isLocked) "🔒" else "🔓"
            val params = subtitleParams ?: return@setOnClickListener
            val useScanZone = prefs.getBoolean("use_scan_zone", false)
            params.flags = buildSubtitleFlags(prefs)
            params.alpha=touchAlpha(prefs)
            if (isLocked) {
                applyGlassTheme(isEditing = false)
                btnResizeHandle?.visibility = View.GONE
                scanZoneView?.visibility = View.GONE
                if (currentFormattedText.isBlank()) {
                    subtitleView?.visibility = View.GONE
                }
            } else {
                applyGlassTheme(isEditing = true)
                btnResizeHandle?.visibility = View.VISIBLE
                if (currentFormattedText.isBlank()) {
                    tvTranslatedText?.text = "Drag or resize box, then tap 🔒 to translate"
                }
                subtitleView?.visibility = View.VISIBLE
                scanZoneView?.visibility = if (useScanZone) View.VISIBLE else View.GONE
            }
            windowManager.updateViewLayout(subtitleView, params)
            if (isLocked) {
                // Locking is the user's "translate now" action, as the hint text promises.
                if (isPaused) {
                    isPaused = false
                    btnTogglePause?.text = "👁️"
                }
                lastOcrKey = ""
                pendingOcrKey = ""
                serviceScope.launch { captureAndTranslate(force = true) }
            }
        }

        btnMoreControls?.setOnClickListener {
            extraControlsShown = !extraControlsShown
            val visibility = if (extraControlsShown) View.VISIBLE else View.GONE
            btnReader?.visibility = visibility
            btnTogglePause?.visibility = visibility
            btnHistory?.visibility = visibility
            btnMoreControls?.text = if (extraControlsShown) "✕" else "⋮"
        }

        btnReader?.setOnClickListener {
            if (readerView?.visibility == View.VISIBLE) {
                readerView?.visibility = View.GONE
            } else {
                historyView?.visibility = View.GONE
                tvReaderContent?.textSize = readerFontSizeSp
                tvReaderContent?.text = if (currentFormattedText.isNotBlank()) {
                    currentFormattedText
                } else {
                    "No translated text yet."
                }
                tvReaderBadge?.text = currentEngineBadge
                readerScroll?.post { readerScroll?.scrollTo(0, 0) }
                readerView?.visibility = View.VISIBLE
            }
        }

        btnTogglePause?.setOnClickListener {
            isPaused = !isPaused
            btnTogglePause?.text = if (isPaused) "🙈" else "👁️"
            if (isPaused) {
                subtitleView?.visibility = View.GONE
                readerView?.visibility = View.GONE
                autoWatchJob?.cancel()
            } else {
                lastOcrKey = ""
                if (isAutoWatch) startAutoWatch()
            }
        }

        btnHistory?.setOnClickListener {
            if (historyView?.visibility == View.VISIBLE) {
                historyView?.visibility = View.GONE
            } else {
                readerView?.visibility = View.GONE
                renderHistoryPopup()
                historyView?.visibility = View.VISIBLE
            }
        }
    }

    private fun renderHistoryPopup() {
        val tv = tvHistoryContent ?: return
        if (dialogueHistory.isEmpty()) {
            tv.text = "No translated dialogue yet."
            return
        }
        val sb = StringBuilder()
        val items = dialogueHistory.toList().asReversed()
        for ((index, entry) in items.withIndex()) {
            val sp = if (!entry.speaker.isNullOrBlank()) "[${entry.speaker}] " else ""
            sb.append("${index + 1}. $sp${entry.translated} (${entry.engineLabel})\n")
            sb.append("   EN: ${entry.original}\n\n")
        }
        tv.text = sb.toString().trim()
    }

    private fun startAutoWatch() {
        autoWatchJob?.cancel()
        autoWatchJob = serviceScope.launch {
            while (isActive && isAutoWatch && !isPaused) {
                if (!isTranslating) {
                    captureAndTranslate(force = false)
                }
                val p=getSharedPreferences("translator_prefs",0)
                val base=p.getInt("watch_interval_ms",450).toLong()
                delay(if(p.getBoolean("adaptive",true)) minOf(3000L,base+idle*180L) else base)
            }
        }
    }

    private fun setTranslatingIndicator(active: Boolean) {
        if (active) {
            tvEngineBadge?.text = "⏳..."
            if (subtitleView?.visibility == View.VISIBLE && currentFormattedText.isBlank()) {
                tvTranslatedText?.text = "Translating..."
            }
            btnTranslateBubble?.alpha = 0.72f
        } else {
            tvEngineBadge?.text = currentEngineBadge
            btnTranslateBubble?.alpha = 1.0f
        }
    }

    private suspend fun captureAndTranslate(force: Boolean) {
        if(isTranslating || isPaused || !isLocked || readerView?.isShown==true || historyView?.isShown==true)return
        if(!force && android.os.SystemClock.elapsedRealtime()<retryAfter)return
        if(cacheVersion!=version){lastOcrKey="";cacheVersion=version}
        idle=minOf(15,idle+1)
        val reader = imageReader ?: return
        isTranslating = true
        try {
            val prefs = getSharedPreferences("translator_prefs", Context.MODE_PRIVATE)
            val isNovelMode = prefs.getBoolean("novel_mode", false)
            val scanZone = buildScanZoneRect()
            var obtained=false
            suspend fun scan():OcrResult? {
                val bitmap=withContext(kotlinx.coroutines.NonCancellable){captureFrame(reader)}?:return null
                obtained=true
                return try {
                    withContext(kotlinx.coroutines.NonCancellable){
                        ocrHelper.extractDialogue(bitmap,0,buildExcludeRects(),scanZone,isNovelMode,prefs.getBoolean("filter",true))
                    }
                } finally {bitmap.recycle()}
            }
            val ocr=scan()
            if(!obtained && force && reader===imageReader && !isPaused && isLocked) {
                Toast.makeText(this,"Screen capture not ready yet. Tap AUTO to retry.",Toast.LENGTH_SHORT).show()
            }
            if(!obtained || reader!==imageReader || isPaused || !isLocked)return
            if (ocr == null || ocr.body.isBlank()) {
                lastOcrKey = ""
                pendingOcrKey = ""
                if (force && currentFormattedText.isBlank()) {
                    tvTranslatedText?.text = "⚠️ No text found in the scan area. Move the box over the text, or turn off Custom scan zone."
                    subtitleView?.visibility = View.VISIBLE
                } else if (isLocked) {
                    subtitleView?.visibility = View.GONE
                }
                return
            }

            ocr.speaker?.takeIf {it.isNotBlank()}?.let(::saveLearnedName)
            val signature=TranslationPolicy.cacheKey(ocr.rawKey,prefs.all,emptyList<String>())
            if (!force && signature == lastOcrKey) {
                pendingOcrKey = ""
                return
            }

            if (!force && ocr.rawKey != pendingOcrKey) {
                pendingOcrKey = ocr.rawKey
                delay(150)
                val stableOcr=scan()
                if (stableOcr == null || stableOcr.rawKey != pendingOcrKey) {
                    return
                }
            }

            pendingOcrKey = ""
            idle=0
            if(!prefs.getBoolean("memory",true))recentContext.clear()
            val context=recentContext.toList()
            val cacheKey=TranslationPolicy.cacheKey(signature,emptyMap<String,String>(),context)

            val cached = translationCache[cacheKey]
            if (cached != null) {
                lastOcrKey=signature
                showTranslation(cached.formattedText, cached.engineLabel)
                return
            }

            setTranslatingIndicator(true)

            val targetLang = prefs.getString("target_lang", "Burmese") ?: "Burmese"
            val speakerColor = prefs.getString("speaker_color", "#4FC3F7") ?: "#4FC3F7"
            val userNamesRaw = prefs.getString("protected_names", "KO Kyaw, Sky, Annie, Your Thoughts") ?: ""
            val glossaryRules = prefs.getString("glossary_rules", "") ?: ""
            val toneMode = prefs.getString("tone_mode", GeminiTranslator.TONE_VN) ?: GeminiTranslator.TONE_VN


            val knownNames = LinkedHashSet<String>().apply {
                add("Your Thoughts")
                addAll(autoLearnedNames)
                userNamesRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
            }

            val result = GeminiTranslator.translate(
                speaker = ocr.speaker,
                body = ocr.body,
                targetLang = targetLang.trim().ifEmpty{"Burmese"},
                vault=Vault(this), prefs=prefs,
                protectedNames = knownNames,
                glossaryRules = glossaryRules,
                toneMode = toneMode,
                isNovelMode = isNovelMode,
                recentContext = context
            )

            if(isPaused || !isLocked || readerView?.isShown==true || historyView?.isShown==true || reader!==imageReader || cacheVersion!=version ||
                signature!=TranslationPolicy.cacheKey(ocr.rawKey,prefs.all,emptyList<String>()))return
            if (result.text.isNotBlank()) {
                lastOcrKey=signature
                if (recentContext.size >= 6) recentContext.removeFirst()
                if(prefs.getBoolean("memory",true))recentContext.addLast(ContextTurn(ocr.speaker, ocr.body, result.text))

                if (dialogueHistory.size >= 25) dialogueHistory.removeFirst()
                dialogueHistory.addLast(HistoryEntry(ocr.speaker, ocr.body, result.text, result.engineLabel))

                val formatted = GlassStyleHelper.formatColoredDialogue(
                    speaker = ocr.speaker,
                    translatedBody = result.text,
                    knownNames = knownNames,
                    speakerColorHex = speakerColor, highlightHex=prefs.getString("highlight","#61F3DB")!!
                )

                if (translationCache.size >= 150) {
                    val firstKey = translationCache.keys.firstOrNull()
                    if (firstKey != null) translationCache.remove(firstKey)
                }
                translationCache[cacheKey] = CachedTranslation(formatted, result.engineLabel)
                showTranslation(formatted, result.engineLabel)
            } else {
                retryAfter=android.os.SystemClock.elapsedRealtime()+12000
                currentEngineBadge = result.engineLabel.ifBlank { "Err" }
                tvEngineBadge?.text = currentEngineBadge
                if (currentFormattedText.isBlank()) {
                    tvTranslatedText?.text = "⚠️ Translation failed (${currentEngineBadge}). Check Keys tab or internet."
                    subtitleView?.visibility = View.VISIBLE
                }
                if(force) Toast.makeText(this,"Translation failed (${currentEngineBadge}). Check API Keys.",Toast.LENGTH_SHORT).show()
            }
        } catch(e:kotlinx.coroutines.CancellationException){
            throw e
        } catch(_:Exception){
            retryAfter=android.os.SystemClock.elapsedRealtime()+5000
            if(force)Toast.makeText(this,"Capture or translation unavailable",Toast.LENGTH_SHORT).show()
        } finally {
            setTranslatingIndicator(false)
            isTranslating = false
        }
    }

    private suspend fun captureFrame(reader: ImageReader): Bitmap? = withContext(Dispatchers.Default) {
        // A static screen produces no new MediaProjection frame, so
        // acquireLatestImage() returns null after the first frame is consumed.
        // Fall back to the last captured frame instead of silently doing nothing.
        val image = reader.acquireLatestImage()
            ?: return@withContext lastFrameBitmap?.takeIf { !it.isRecycled }
                ?.copy(Bitmap.Config.ARGB_8888, false)
        try {
            val screenWidth=image.width
            val screenHeight=image.height
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * screenWidth
            val paddedWidth = screenWidth + rowPadding / pixelStride
            val fullBitmap = Bitmap.createBitmap(
                paddedWidth,
                screenHeight,
                Bitmap.Config.ARGB_8888
            )
            var retained=false
            val result = try {
                fullBitmap.copyPixelsFromBuffer(buffer)
                if (paddedWidth == screenWidth) {
                    retained=true
                    fullBitmap
                } else {
                    Bitmap.createBitmap(fullBitmap, 0, 0, screenWidth, screenHeight)
                }
            } finally {
                if(!retained)fullBitmap.recycle()
            }
            lastFrameBitmap?.recycle()
            lastFrameBitmap = result.copy(Bitmap.Config.ARGB_8888, false)
            result
        } finally {
            image.close()
        }
    }

    private fun showTranslation(text: CharSequence, engineLabel: String) {
        currentFormattedText = text
        currentEngineBadge = engineLabel
        applyGlassTheme(isEditing = !isLocked)
        tvTranslatedText?.text = text
        tvEngineBadge?.text = engineLabel
        subtitleScroll?.post { subtitleScroll?.scrollTo(0, 0) }
        subtitleView?.visibility = View.VISIBLE

        if (readerView?.visibility == View.VISIBLE) {
            tvReaderContent?.text = text
            tvReaderBadge?.text = engineLabel
            readerScroll?.post { readerScroll?.scrollTo(0, 0) }
        }
    }

    private fun buildScanZoneRect(): Rect? {
        val prefs = getSharedPreferences("translator_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("use_scan_zone", false)) return null
        val p = scanZoneParams ?: return null
        return Rect(p.x, p.y, p.x + p.width, p.y + p.height)
    }

    private fun buildExcludeRects(): List<Rect> {
        val rects = mutableListOf<Rect>()
        for(v in listOfNotNull(subtitleView,controlsView,readerView,historyView,scanZoneView)){
            if(!v.isShown)continue
            val xy=IntArray(2)
            v.getLocationOnScreen(xy)
            rects.add(Rect(xy[0],xy[1],xy[0]+v.width,xy[1]+v.height))
        }
        return rects
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "translator_channel",
                "Screen & Novel Translator",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun startAsForeground() {
        val stopIntent = Intent(this, TranslatorService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, "translator_channel")
            .setContentTitle("Screen & Novel Translator v4.2.2 PRO")
            .setContentText("On-device OCR • Screen capture active")
            .setSmallIcon(R.drawable.ic_translate)
            .addAction(0, "Stop", stopPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        running=false
        active=null
        serviceScope.cancel()
        ocrHelper.close()
        autoWatchJob?.cancel()
        virtualDisplay?.release()
        lastFrameBitmap?.recycle()
        lastFrameBitmap = null
        imageReader?.close()
        mediaProjection?.unregisterCallback(projectionCallback)
        mediaProjection?.stop()
        listOfNotNull(controlsView,subtitleView,historyView,readerView,scanZoneView).forEach {
            if(it.isAttachedToWindow)runCatching {windowManager.removeView(it)}
        }
    }
}
