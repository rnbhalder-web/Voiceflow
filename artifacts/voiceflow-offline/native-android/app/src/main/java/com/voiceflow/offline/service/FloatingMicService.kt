package com.voiceflow.offline.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import android.content.pm.ServiceInfo
import com.voiceflow.offline.R
import com.voiceflow.offline.speech.OfflineSpeechEngine
import com.voiceflow.offline.speech.SpeechState
import com.voiceflow.offline.speech.VoiceLanguage
import com.voiceflow.offline.speech.VoicePunctuationNormalizer

class FloatingMicService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: ImageButton? = null
    private var params: WindowManager.LayoutParams? = null
    private var engine: OfflineSpeechEngine? = null
    private var listening = false
    private var selectedLanguage = VoiceLanguage.BENGALI
    private var transcriptBuffer = ""
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var collapseRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Floating microphone is active")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        if (Settings.canDrawOverlays(this)) addBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        selectedLanguage = VoiceLanguage.fromTag(intent?.getStringExtra(EXTRA_LANGUAGE))
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun addBubble() {
        if (bubble != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val button = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(75, 95, 214))
            }
            contentDescription = "VoiceFlow microphone"
            setPadding(dp(13), dp(13), dp(13), dp(13))
            setOnTouchListener(touchListener)
        }
        bubble = button
        val windowParams = WindowManager.LayoutParams(
            dp(52),
            dp(52),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(240)
        }
        params = windowParams
        windowManager.addView(button, windowParams)
        scheduleCollapse()
    }

    private val touchListener = View.OnTouchListener { _, event ->
        val view = bubble ?: return@OnTouchListener false
        val layout = params ?: return@OnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.rawX
                lastY = event.rawY
                downX = event.rawX
                downY = event.rawY
                expand()
                true
            }
            MotionEvent.ACTION_MOVE -> {
                layout.x += (event.rawX - lastX).toInt()
                layout.y += (event.rawY - lastY).toInt()
                lastX = event.rawX
                lastY = event.rawY
                windowManager.updateViewLayout(view, layout)
                true
            }
            MotionEvent.ACTION_UP -> {
                val moved = kotlin.math.abs(event.rawX - downX) + kotlin.math.abs(event.rawY - downY)
                if (moved < dp(8)) toggleListening()
                dockToNearestEdge()
                true
            }
            else -> false
        }
    }

    private fun toggleListening() {
        if (listening) {
            listening = false
            engine?.stop()
            engine = null
            scheduleCollapse()
            return
        }
        listening = true
        transcriptBuffer = ""
        engine = OfflineSpeechEngine(
            context = this,
            onText = { transcript ->
                transcriptBuffer = VoicePunctuationNormalizer.append(
                    current = transcriptBuffer,
                    incoming = transcript,
                    language = selectedLanguage,
                )
                TextInsertionController.insert(this, transcriptBuffer)
            },
            onState = { state ->
                if (state is SpeechState.Error) showError(state.message)
            },
        ).also { it.start(selectedLanguage) }
        scheduleCollapse()
    }

    private fun dockToNearestEdge() {
        val view = bubble ?: return
        val layout = params ?: return
        val displayWidth = resources.displayMetrics.widthPixels
        layout.x = if (layout.x < displayWidth / 2) dp(8) else displayWidth - dp(60)
        windowManager.updateViewLayout(view, layout)
    }

    private fun expand() {
        bubble?.layoutParams?.width = dp(52)
        bubble?.layoutParams?.height = dp(52)
    }

    private fun scheduleCollapse() {
        collapseRunnable?.let { bubble?.removeCallbacks(it) }
        collapseRunnable = Runnable {
            if (!listening) {
                bubble?.layoutParams?.width = dp(34)
                bubble?.layoutParams?.height = dp(34)
                bubble?.requestLayout()
            }
        }
        bubble?.postDelayed(collapseRunnable, 5_000L)
    }

    private fun showError(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        collapseRunnable?.let { bubble?.removeCallbacks(it) }
        engine?.stop()
        transcriptBuffer = ""
        bubble?.let { windowManager.removeView(it) }
        bubble = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.overlay_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "voiceflow-overlay"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.voiceflow.offline.STOP_OVERLAY"

        fun start(context: android.content.Context, languageTag: String) {
            if (!Settings.canDrawOverlays(context)) return
            ContextCompat.startForegroundService(
                context,
                Intent(context, FloatingMicService::class.java).putExtra(EXTRA_LANGUAGE, languageTag),
            )
        }

        private const val EXTRA_LANGUAGE = "voiceflow.language"
    }
}