package com.sabr.livelyrics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class LyricsOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.sabr.livelyrics.START"
        const val ACTION_STOP = "com.sabr.livelyrics.STOP"
        const val ACTION_TOGGLE_FORMAT = "com.sabr.livelyrics.TOGGLE_FORMAT"
        const val ACTION_OFFSET_DELTA = "com.sabr.livelyrics.OFFSET_DELTA"
        const val EXTRA_DELTA_MS = "deltaMs"
        private const val CHANNEL_ID = "live_lyrics_overlay"

        @Volatile var isRunning: Boolean = false
        @Volatile var uniformMode: Boolean = false
        @Volatile var offsetMs: Long = 0L
        val lastDebug = MutableStateFlow("Idle")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var windowManager: WindowManager
    private var container: LinearLayout? = null
    private val lineViews = mutableListOf<TextView>()

    private var currentLyrics: List<LyricLine> = emptyList()
    private var lastTrackKey: String = ""
    private var syncJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_FORMAT -> {
                uniformMode = !uniformMode
                renderLines(-1)
                return START_STICKY
            }
            ACTION_OFFSET_DELTA -> {
                offsetMs += intent.getLongExtra(EXTRA_DELTA_MS, 0L)
                return START_STICKY
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(101, buildNotification())
        }
        isRunning = true
        ensureOverlayView()
        startSyncLoop()
        return START_STICKY
    }

    private fun ensureOverlayView() {
        if (container != null) return
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 18, 28, 18)
        }
        repeat(9) {
            val tv = TextView(this).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setTextColor(Color.WHITE)
                setShadowLayer(12f, 0f, 3f, Color.argb(230, 0, 0, 0))
                setPadding(0, 6, 0, 6)
            }
            lineViews.add(tv)
            layout.addView(tv)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 140
        }

        container = layout
        windowManager.addView(layout, params)
    }

    private fun startSyncLoop() {
        syncJob?.cancel()
        syncJob = scope.launch {
            var lastIdx = -2
            while (true) {
                MediaSessionMonitorService.refreshFromManager(this@LyricsOverlayService)
                val track = MediaSessionMonitorService.currentTrack.value
                if (track != null) {
                    val key = "${track.title}|${track.artist}"
                    if (key != lastTrackKey) {
                        lastTrackKey = key
                        currentLyrics = emptyList()
                        lastIdx = -2
                        showStatus("Fetching lyrics for ${track.title}...")
                        lastDebug.value = "Fetching: ${track.title} | ${track.artist}"
                        android.util.Log.e("LiveLyrics", lastDebug.value)
                        currentLyrics = LyricsRepository.fetchLyrics(track.title, track.artist)
                        lastDebug.value = "Track: ${track.title} | ${track.artist} -> ${currentLyrics.size} lines"
                        android.util.Log.e("LiveLyrics", lastDebug.value)
                        if (currentLyrics.isEmpty()) {
                            showStatus("No lyrics found")
                        }
                    }

                    if (currentLyrics.isNotEmpty()) {
                        val elapsed = if (track.isPlaying) {
                            SystemClock.elapsedRealtime() - track.updatedAtElapsedMs
                        } else 0L
                        val posMs = track.positionMs + elapsed + offsetMs
                        val idx = currentLyrics.indexOfLast { it.timestampMs <= posMs }
                        if (idx != lastIdx) {
                            lastIdx = idx
                            renderLines(idx)
                        }
                    }
                } else {
                    lastDebug.value = "No active track"
                    showStatus("Play music to show live lyrics")
                }
                delay(200)
            }
        }
    }

    private fun showStatus(msg: String) {
        lineViews.forEachIndexed { i, tv ->
            if (i == 4) {
                tv.visibility = View.VISIBLE
                tv.text = msg
                tv.alpha = 0.9f
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                tv.typeface = Typeface.DEFAULT_BOLD
            } else {
                tv.visibility = View.INVISIBLE
            }
        }
    }

    private fun renderLines(activeIdx: Int) {
        if (currentLyrics.isEmpty()) return
        val center = activeIdx.coerceAtLeast(0)
        val half = lineViews.size / 2

        for (slot in lineViews.indices) {
            val idx = center - half + slot
            val tv = lineViews[slot]
            if (idx !in currentLyrics.indices) {
                tv.visibility = View.INVISIBLE
                continue
            }
            tv.visibility = View.VISIBLE
            tv.text = currentLyrics[idx].text

            val dist = abs(idx - center)
            if (uniformMode) {
                tv.alpha = 0.92f
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                tv.typeface = Typeface.DEFAULT_BOLD
            } else {
                when (dist) {
                    0 -> {
                        tv.alpha = 1.0f
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                        tv.typeface = Typeface.DEFAULT_BOLD
                    }
                    1 -> {
                        tv.alpha = 0.85f
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                        tv.typeface = Typeface.DEFAULT_BOLD
                    }
                    2 -> {
                        tv.alpha = 0.62f
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                        tv.typeface = Typeface.DEFAULT
                    }
                    else -> {
                        tv.alpha = 0.38f
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        tv.typeface = Typeface.DEFAULT
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        syncJob?.cancel()
        scope.cancel()
        container?.let { runCatching { windowManager.removeView(it) } }
        container = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Live Lyrics Overlay",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Live Lyrics Active")
            .setContentText("Floating lyrics over apps")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
}
