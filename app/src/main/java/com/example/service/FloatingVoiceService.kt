package com.example.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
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
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.BubblePreferencesRepository
import com.example.core.BubbleSettings
import com.example.core.CustomIconStorage
import com.example.core.RecognitionMode
import com.example.core.RuntimeStatus
import com.example.core.SpeechLocale
import com.example.core.SpeechUiState
import com.example.core.TextDeliveryMode
import com.example.core.VoiceRecognitionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Floating draggable voice bubble overlay service that works above other apps and keyboards
 * using TYPE_APPLICATION_OVERLAY + FLAG_NOT_FOCUSABLE.
 */
class FloatingVoiceService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var prefsRepo: BubblePreferencesRepository
    private lateinit var speechManager: VoiceRecognitionManager

    private var currentSettings: BubbleSettings = BubbleSettings()
    private var cachedCustomIconPath: String? = null
    private var cachedCustomBitmap: Bitmap? = null

    private var bubbleRoot: FrameLayout? = null
    private var haloView: View? = null
    private var circleView: FrameLayout? = null
    private var iconView: ImageView? = null
    private var langBadgeView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var pillRoot: LinearLayout? = null
    private var pillTextView: TextView? = null
    private var pillParams: WindowManager.LayoutParams? = null

    private var menuRoot: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var isMenuVisible = false
    private var isServiceDestroyed = false
    private var isVisualListening = false

    private var hidePillRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefsRepo = BubblePreferencesRepository(applicationContext)
        speechManager = VoiceRecognitionManager(applicationContext)

        createNotificationChannel()
        if (!startForegroundSafe()) {
            stopSelf()
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Please allow Display Over Apps permission", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }

        setupSpeechCallbacks()
        createBubbleOverlay()
        observeSettingsAndSpeech()

        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_LISTENING -> {
                toggleListening()
            }
            ACTION_RESET_POSITION -> {
                resetBubblePosition()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isServiceDestroyed = true
        _isRunning.value = false
        _runtimeStatus.value = RuntimeStatus.Idle
        mainHandler.removeCallbacksAndMessages(null)
        speechManager.destroy()
        removeOverlaySafely(menuRoot)
        removeOverlaySafely(pillRoot)
        removeOverlaySafely(bubbleRoot)
        menuRoot = null
        pillRoot = null
        bubbleRoot = null
        cachedCustomBitmap?.recycle()
        cachedCustomBitmap = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafe(): Boolean {
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (!PermissionHelper.hasMicrophonePermission(this)) {
                    return false
                }
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bubble_mic)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.notification_action_stop), stopIntent)
            .build()
    }

    private fun setupSpeechCallbacks() {
        speechManager.onPartialTranscript = { partial ->
            runOnMain {
                if (isServiceDestroyed) return@runOnMain
                _runtimeStatus.value = RuntimeStatus.Typing(partial)
                if (currentSettings.showTranscriptPill) {
                    showPill(partial, isError = false, autoHideMs = 0L)
                }
            }
        }

        speechManager.onFinalTranscript = { punctuated, _, locale, modeUsed ->
            runOnMain {
                if (isServiceDestroyed) return@runOnMain
                _runtimeStatus.value = RuntimeStatus.Idle
                val isBn = currentSettings.uiLanguage.code == "bn"
                val deliveryMode = currentSettings.textDeliveryMode

                val (feedback, isError, pillClickAction) = when (deliveryMode) {
                    TextDeliveryMode.DIRECT_ONLY -> {
                        val inserted = KothaVoiceImeService.commitText(punctuated) ||
                            VoiceAccessibilityService.insertText(punctuated)
                        when {
                            inserted -> Triple("✓ $punctuated", false, null)
                            !PermissionHelper.isAccessibilityServiceEnabled(this) &&
                                !KothaVoiceImeService.isInputActive.value -> Triple(
                                if (isBn) "সরাসরি লিখতে অটো-টাইপ চালু করুন (ট্যাপ)" else "Tap to enable Auto-Type service",
                                true,
                                { PermissionHelper.openAccessibilitySettings(this) },
                            )
                            !VoiceAccessibilityService.isConnected.value &&
                                !KothaVoiceImeService.isInputActive.value -> Triple(
                                if (isBn) "অটো-টাইপ সংযোগ বিচ্ছিন্ন — বন্ধ করে আবার চালু করুন" else "Auto-Type disconnected — toggle Off/On in Settings",
                                true,
                                { PermissionHelper.openAccessibilitySettings(this) },
                            )
                            else -> Triple(
                                if (isBn) "ইনপুট বক্সে কার্সার রেখে আবার বলুন" else "Place cursor in a text box and retry",
                                true,
                                { PermissionHelper.showInputMethodPicker(this) },
                            )
                        }
                    }
                    TextDeliveryMode.DIRECT_WITH_FALLBACK -> {
                        val inserted = KothaVoiceImeService.commitText(punctuated) ||
                            VoiceAccessibilityService.insertText(punctuated)
                        if (inserted) {
                            Triple("✓ $punctuated", false, null)
                        } else {
                            copyToClipboard(punctuated)
                            Triple(
                                if (isBn) "কপি হয়েছে: $punctuated" else "Copied: $punctuated",
                                false,
                                null,
                            )
                        }
                    }
                    TextDeliveryMode.CLIPBOARD_ONLY -> {
                        copyToClipboard(punctuated)
                        Triple(
                            if (isBn) "কপি হয়েছে: $punctuated" else "Copied: $punctuated",
                            false,
                            null,
                        )
                    }
                }

                scope.launch {
                    prefsRepo.addHistoryEntry(
                        text = punctuated,
                        locale = locale,
                        modeUsed = modeUsed,
                        autoPunctuated = currentSettings.autoPunctuation,
                    )
                }

                if (currentSettings.showTranscriptPill || isError) {
                    showPill(feedback, isError = isError, autoHideMs = 3200L, onClick = pillClickAction)
                } else {
                    Toast.makeText(this, feedback, Toast.LENGTH_SHORT).show()
                }
                vibrateLight()
                speechManager.resetToIdle()
            }
        }

        speechManager.onErrorEvent = { bn, en ->
            runOnMain {
                if (isServiceDestroyed) return@runOnMain
                val msg = if (currentSettings.uiLanguage.code == "bn") bn else en
                _runtimeStatus.value = RuntimeStatus.Error(msg)
                showPill(msg, isError = true, autoHideMs = 3200L)
                mainHandler.postDelayed({
                    if (!isServiceDestroyed && _runtimeStatus.value is RuntimeStatus.Error) {
                        _runtimeStatus.value = RuntimeStatus.Idle
                    }
                }, 2200L)
            }
        }
    }

    private fun observeSettingsAndSpeech() {
        scope.launch {
            prefsRepo.settingsFlow.collect { settings ->
                currentSettings = settings
                applyBubbleVisuals(settings)
                if (isMenuVisible) {
                    rebuildQuickMenu()
                }
            }
        }

        scope.launch {
            speechManager.state.collect { state ->
                when (state) {
                    is SpeechUiState.Idle -> {
                        _runtimeStatus.value = RuntimeStatus.Idle
                        haloView?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(0f)?.setDuration(180)?.start()
                        applyBubbleVisuals(currentSettings)
                    }
                    is SpeechUiState.Starting -> {
                        _runtimeStatus.value = RuntimeStatus.Listening
                        haloView?.animate()?.scaleX(1.22f)?.scaleY(1.22f)?.alpha(0.35f)?.setDuration(160)?.start()
                        if (currentSettings.showTranscriptPill) {
                            val label = if (currentSettings.speechLocale.isBengali) "শুনছি…" else "Listening…"
                            showPill(label, isError = false, autoHideMs = 0L)
                        }
                    }
                    is SpeechUiState.Listening -> {
                        _runtimeStatus.value = RuntimeStatus.Listening
                        val scale = 1.15f + (state.rmsDb / 12f) * 0.28f
                        haloView?.scaleX = scale
                        haloView?.scaleY = scale
                        haloView?.alpha = 0.42f
                        if (!isVisualListening) {
                            applyBubbleVisuals(currentSettings, listening = true)
                        }
                    }
                    is SpeechUiState.Processing -> {
                        _runtimeStatus.value = RuntimeStatus.Processing
                        if (isVisualListening) {
                            applyBubbleVisuals(currentSettings, listening = false)
                        }
                        if (currentSettings.showTranscriptPill) {
                            val label = if (currentSettings.speechLocale.isBengali) "রূপান্তর হচ্ছে…" else "Processing…"
                            showPill(label, isError = false, autoHideMs = 0L)
                        }
                    }
                    is SpeechUiState.Success -> Unit
                    is SpeechUiState.Error -> {
                        haloView?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(0f)?.setDuration(160)?.start()
                        applyBubbleVisuals(currentSettings, listening = false)
                    }
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBubbleOverlay() {
        val dm = resources.displayMetrics
        val defaultX = dm.widthPixels - dp(86)
        val defaultY = (dm.heightPixels * 0.56f).toInt()

        val root = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        val halo = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FFFF6B4A"))
            }
            alpha = 0f
        }

        val circle = FrameLayout(this).apply {
            elevation = dp(8).toFloat()
        }

        val icon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        circle.addView(icon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        val badge = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(4), dp(1), dp(4), dp(1))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#FF102024"))
                setStroke(dp(1), Color.WHITE)
            }
        }

        root.addView(halo, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        root.addView(circle, FrameLayout.LayoutParams(dp(62), dp(62), Gravity.CENTER))
        root.addView(
            badge,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = dp(4)
                bottomMargin = dp(4)
            },
        )

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            dp(86),
            dp(86),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (currentSettings.bubblePosX >= 0) currentSettings.bubblePosX else defaultX
            y = if (currentSettings.bubblePosY >= 0) currentSettings.bubblePosY else defaultY
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                vibrateLight()
                toggleQuickMenu()
            }
        }

        root.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressed = false
                    mainHandler.postDelayed(longPressRunnable, 480L)
                    root.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (isMenuVisible) hideQuickMenu()
                    }
                    if (moved) {
                        val maxW = (resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0)
                        val maxH = (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(0)
                        params.x = (initialX + dx).coerceIn(0, maxW)
                        params.y = (initialY + dy).coerceIn(0, maxH)
                        runCatching { windowManager.updateViewLayout(root, params) }
                        repositionPillIfVisible()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    root.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (!moved && !longPressed && event.actionMasked == MotionEvent.ACTION_UP) {
                        if (isMenuVisible) {
                            hideQuickMenu()
                        } else {
                            vibrateLight()
                            toggleListening()
                        }
                    } else if (moved) {
                        if (currentSettings.snapToEdge) {
                            snapBubbleToNearestEdge()
                        } else {
                            scope.launch { prefsRepo.savePosition(params.x, params.y) }
                        }
                    }
                    true
                }
                else -> false
            }
        }

        bubbleRoot = root
        haloView = halo
        circleView = circle
        iconView = icon
        langBadgeView = badge
        bubbleParams = params

        runCatching { windowManager.addView(root, params) }
        applyBubbleVisuals(currentSettings)
    }

    private fun applyBubbleVisuals(settings: BubbleSettings, listening: Boolean = false) {
        if (isServiceDestroyed) return
        isVisualListening = listening
        val root = bubbleRoot ?: return
        val circle = circleView ?: return
        val halo = haloView ?: return
        val icon = iconView ?: return
        val badge = langBadgeView ?: return
        val params = bubbleParams ?: return

        val isTiny = settings.bubbleSizeDp < 38f
        val bubblePx = dp(settings.bubbleSizeDp.toInt().coerceIn(28, 96))
        val containerPx = maxOf(dp(48), bubblePx + dp(24))

        params.width = containerPx
        params.height = containerPx
        if (settings.bubblePosX >= 0 && settings.bubblePosY >= 0 && !root.isPressed) {
            val maxW = (resources.displayMetrics.widthPixels - containerPx).coerceAtLeast(0)
            val maxH = (resources.displayMetrics.heightPixels - containerPx).coerceAtLeast(0)
            params.x = params.x.coerceIn(0, maxW)
            params.y = params.y.coerceIn(0, maxH)
        }

        circle.layoutParams = (circle.layoutParams as FrameLayout.LayoutParams).apply {
            width = bubblePx
            height = bubblePx
            gravity = Gravity.CENTER
        }
        halo.layoutParams = (halo.layoutParams as FrameLayout.LayoutParams).apply {
            width = bubblePx + dp(16)
            height = bubblePx + dp(16)
            gravity = Gravity.CENTER
        }

        val activeBgColor = if (listening) Color.parseColor("#FFFF6B4A") else settings.bubbleColor.primaryHex.toInt()
        val ringColor = if (listening) Color.WHITE else settings.bubbleColor.ringHex.toInt()

        circle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(activeBgColor)
            setStroke(if (isTiny) dp(1).coerceAtLeast(1) else dp(2), ringColor)
        }
        halo.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (listening) Color.parseColor("#FFFF6B4A") else settings.bubbleColor.accentHex.toInt())
        }

        // Custom bitmap or vector icon
        if (settings.customIconPath != cachedCustomIconPath) {
            cachedCustomBitmap?.recycle()
            cachedCustomBitmap = CustomIconStorage.loadBitmap(settings.customIconPath)
            cachedCustomIconPath = settings.customIconPath
        }

        val customBmp = cachedCustomBitmap
        if (customBmp != null && !listening) {
            icon.setImageBitmap(customBmp)
            icon.setPadding(0, 0, 0, 0)
            icon.colorFilter = null
            icon.clipToOutline = true
            icon.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            icon.background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        } else {
            val pad = (bubblePx * if (isTiny) 0.22f else 0.25f).toInt()
            icon.setImageResource(
                if (listening) R.drawable.ic_bubble_wave else settings.iconStyle.drawableRes,
            )
            icon.setPadding(pad, pad, pad, pad)
            icon.setColorFilter(Color.WHITE)
            icon.background = null
            icon.clipToOutline = false
        }

        circle.alpha = if (listening) 1f else settings.bubbleOpacity.coerceIn(0.25f, 1.0f)
        badge.visibility = if (settings.showLanguageBadge) View.VISIBLE else View.GONE
        badge.text = settings.speechLocale.shortBadge
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isTiny) 7.5f else 9f)
        badge.setPadding(
            if (isTiny) dp(3) else dp(4),
            if (isTiny) 0 else dp(1),
            if (isTiny) dp(3) else dp(4),
            if (isTiny) 0 else dp(1),
        )
        badge.alpha = if (listening) 1f else settings.bubbleOpacity.coerceIn(0.4f, 1.0f)

        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun snapBubbleToNearestEdge() {
        val root = bubbleRoot ?: return
        val params = bubbleParams ?: return
        val dm = resources.displayMetrics
        val margin = dp(8)
        val targetX = if (params.x + params.width / 2 < dm.widthPixels / 2) {
            margin
        } else {
            (dm.widthPixels - params.width - margin).coerceAtLeast(0)
        }
        ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(root, params) }
                repositionPillIfVisible()
            }
            start()
        }
        scope.launch { prefsRepo.savePosition(targetX, params.y) }
    }

    private fun resetBubblePosition() {
        val root = bubbleRoot ?: return
        val params = bubbleParams ?: return
        val dm = resources.displayMetrics
        params.x = (dm.widthPixels - params.width - dp(12)).coerceAtLeast(0)
        params.y = (dm.heightPixels * 0.56f).toInt()
        runCatching { windowManager.updateViewLayout(root, params) }
        scope.launch { prefsRepo.savePosition(params.x, params.y) }
    }

    private fun toggleListening() {
        val state = speechManager.state.value
        if (state is SpeechUiState.Listening || state is SpeechUiState.Starting) {
            speechManager.stopListening()
        } else {
            if (!PermissionHelper.hasMicrophonePermission(this)) {
                showPill(
                    if (currentSettings.uiLanguage.code == "bn") "মাইক্রোফোন পারমিশন দিন" else "Grant Microphone permission",
                    isError = true,
                    autoHideMs = 2600L,
                )
                return
            }
            speechManager.startListening(currentSettings)
        }
    }

    private fun showPill(
        text: String,
        isError: Boolean,
        autoHideMs: Long,
        onClick: (() -> Unit)? = null,
    ) {
        if (isServiceDestroyed) return
        hidePillRunnable?.let { mainHandler.removeCallbacks(it) }

        if (pillRoot == null) {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                elevation = dp(6).toFloat()
            }
            val tv = TextView(this).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 2
                maxWidth = dp(220)
            }
            container.addView(tv)
            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            pillRoot = container
            pillTextView = tv
            pillParams = params
            runCatching { windowManager.addView(container, params) }
        }

        val container = pillRoot ?: return
        val tv = pillTextView ?: return
        container.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(if (isError) Color.parseColor("#E6C62828") else Color.parseColor("#E6112023"))
            setStroke(dp(1), Color.parseColor("#55FFFFFF"))
        }
        container.setOnClickListener(
            if (onClick != null) {
                View.OnClickListener {
                    onClick()
                    removeOverlaySafely(pillRoot)
                    pillRoot = null
                    pillTextView = null
                    pillParams = null
                }
            } else {
                null
            },
        )
        tv.text = text
        repositionPillIfVisible()

        if (autoHideMs > 0L) {
            val r = Runnable {
                removeOverlaySafely(pillRoot)
                pillRoot = null
                pillTextView = null
                pillParams = null
            }
            hidePillRunnable = r
            mainHandler.postDelayed(r, autoHideMs)
        }
    }

    private fun repositionPillIfVisible() {
        val pill = pillRoot ?: return
        val pParams = pillParams ?: return
        val bParams = bubbleParams ?: return
        val dm = resources.displayMetrics
        val onRightHalf = bParams.x + bParams.width / 2 > dm.widthPixels / 2
        pParams.x = if (onRightHalf) {
            (bParams.x - dp(210)).coerceAtLeast(dp(8))
        } else {
            (bParams.x + bParams.width + dp(6)).coerceAtMost(dm.widthPixels - dp(120))
        }
        pParams.y = (bParams.y + bParams.height / 4).coerceAtLeast(dp(32))
        runCatching { windowManager.updateViewLayout(pill, pParams) }
    }

    private fun toggleQuickMenu() {
        if (isMenuVisible) {
            hideQuickMenu()
        } else {
            rebuildQuickMenu()
        }
    }

    private fun rebuildQuickMenu() {
        removeOverlaySafely(menuRoot)
        val bParams = bubbleParams ?: return
        val isBn = currentSettings.uiLanguage.code == "bn"

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            elevation = dp(10).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#F2112023"))
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }

        fun addChip(label: String, highlight: Boolean = false, onClick: () -> Unit) {
            val chip = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(
                        if (highlight) currentSettings.bubbleColor.primaryHex.toInt()
                        else Color.parseColor("#2AFFFFFF"),
                    )
                }
                setOnClickListener {
                    vibrateLight()
                    onClick()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(6)
            }
            menu.addView(chip, lp)
        }

        // Toggle Bengali <-> English
        val nextLocale = if (currentSettings.speechLocale.isBengali) SpeechLocale.EN_US else SpeechLocale.BN_BD
        addChip(
            label = currentSettings.speechLocale.shortBadge,
            highlight = true,
        ) {
            scope.launch { prefsRepo.update { it.copy(speechLocale = nextLocale) } }
        }

        // Toggle Offline / Online / Auto
        val modeLabel = when (currentSettings.recognitionMode) {
            RecognitionMode.OFFLINE -> if (isBn) "অফলাইন" else "OFF"
            RecognitionMode.ONLINE -> if (isBn) "অনলাইন" else "ON"
            RecognitionMode.AUTO -> if (isBn) "অটো" else "AUTO"
        }
        val nextMode = when (currentSettings.recognitionMode) {
            RecognitionMode.AUTO -> RecognitionMode.OFFLINE
            RecognitionMode.OFFLINE -> RecognitionMode.ONLINE
            RecognitionMode.ONLINE -> RecognitionMode.AUTO
        }
        addChip(label = modeLabel, highlight = currentSettings.recognitionMode == RecognitionMode.OFFLINE) {
            scope.launch { prefsRepo.update { it.copy(recognitionMode = nextMode) } }
        }

        // Toggle Auto-Punctuation
        addChip(label = "। ?", highlight = currentSettings.autoPunctuation) {
            scope.launch { prefsRepo.update { it.copy(autoPunctuation = !it.autoPunctuation) } }
        }

        // Toggle Direct Insert Only vs Fallback Copy vs Copy Only
        val deliveryLabel = when (currentSettings.textDeliveryMode) {
            TextDeliveryMode.DIRECT_ONLY -> if (isBn) "টাইপ" else "Type"
            TextDeliveryMode.DIRECT_WITH_FALLBACK -> if (isBn) "টাইপ+" else "Type+"
            TextDeliveryMode.CLIPBOARD_ONLY -> if (isBn) "কপি" else "Copy"
        }
        val nextDelivery = when (currentSettings.textDeliveryMode) {
            TextDeliveryMode.DIRECT_ONLY -> TextDeliveryMode.DIRECT_WITH_FALLBACK
            TextDeliveryMode.DIRECT_WITH_FALLBACK -> TextDeliveryMode.CLIPBOARD_ONLY
            TextDeliveryMode.CLIPBOARD_ONLY -> TextDeliveryMode.DIRECT_ONLY
        }
        addChip(label = deliveryLabel, highlight = currentSettings.textDeliveryMode == TextDeliveryMode.DIRECT_ONLY) {
            scope.launch {
                prefsRepo.update {
                    it.copy(
                        textDeliveryMode = nextDelivery,
                        autoCopyClipboard = nextDelivery != TextDeliveryMode.DIRECT_ONLY,
                    )
                }
            }
        }

        // Open App
        addChip(label = if (isBn) "অ্যাপ" else "App") {
            hideQuickMenu()
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
            )
        }

        // Close bubble
        addChip(label = "✕") {
            hideQuickMenu()
            stopSelf()
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val dm = resources.displayMetrics
        val menuY = (bParams.y - dp(56)).coerceAtLeast(dp(36))
        val menuX = (bParams.x - dp(120)).coerceIn(dp(8), (dm.widthPixels - dp(290)).coerceAtLeast(dp(8)))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = menuX
            y = menuY
        }

        menuRoot = menu
        menuParams = params
        isMenuVisible = true
        runCatching { windowManager.addView(menu, params) }
    }

    private fun hideQuickMenu() {
        removeOverlaySafely(menuRoot)
        menuRoot = null
        menuParams = null
        isMenuVisible = false
    }

    private fun copyToClipboard(text: String) {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText("Kotha Bubble", text))
        }
    }

    private fun vibrateLight() {
        if (!currentSettings.vibrateOnTap) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(24L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(24L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(24L)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun removeOverlaySafely(view: View?) {
        if (view != null) {
            runOnMain { runCatching { windowManager.removeView(view) } }
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    companion object {
        const val ACTION_STOP = "com.example.kothabubble.STOP"
        const val ACTION_START_LISTENING = "com.example.kothabubble.LISTEN"
        const val ACTION_RESET_POSITION = "com.example.kothabubble.RESET_POS"
        private const val CHANNEL_ID = "kotha_bubble_channel"
        private const val NOTIFICATION_ID = 1042

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _runtimeStatus = MutableStateFlow<RuntimeStatus>(RuntimeStatus.Idle)
        val runtimeStatus: StateFlow<RuntimeStatus> = _runtimeStatus.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingVoiceService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingVoiceService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun resetPosition(context: Context) {
            val intent = Intent(context, FloatingVoiceService::class.java).setAction(ACTION_RESET_POSITION)
            context.startService(intent)
        }
    }
}
