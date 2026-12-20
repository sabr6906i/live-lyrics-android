package com.sabr.livelyrics

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LiveLyricsControlScreen(
                        hasOverlayPerm = { Settings.canDrawOverlays(this) },
                        hasNotifPerm = { isNotificationServiceEnabled() },
                        onRequestOverlay = {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onRequestNotif = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onStartOverlay = {
                            startForegroundService(
                                Intent(this, LyricsOverlayService::class.java).apply {
                                    action = LyricsOverlayService.ACTION_START
                                }
                            )
                        },
                        onStopOverlay = {
                            startService(
                                Intent(this, LyricsOverlayService::class.java).apply {
                                    action = LyricsOverlayService.ACTION_STOP
                                }
                            )
                        },
                        onToggleFormat = {
                            startService(
                                Intent(this, LyricsOverlayService::class.java).apply {
                                    action = LyricsOverlayService.ACTION_TOGGLE_FORMAT
                                }
                            )
                        },
                        onNudgeOffset = { deltaMs ->
                            startService(
                                Intent(this, LyricsOverlayService::class.java).apply {
                                    action = LyricsOverlayService.ACTION_OFFSET_DELTA
                                    putExtra(LyricsOverlayService.EXTRA_DELTA_MS, deltaMs)
                                }
                            )
                        }
                    )
                }
            }
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, MediaSessionMonitorService::class.java).flattenToString()
        return flat.split(":").any { it.equals(me, ignoreCase = true) }
    }
}

@Composable
private fun LiveLyricsControlScreen(
    hasOverlayPerm: () -> Boolean,
    hasNotifPerm: () -> Boolean,
    onRequestOverlay: () -> Unit,
    onRequestNotif: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onToggleFormat: () -> Unit,
    onNudgeOffset: (Long) -> Unit
) {
    var running by remember { mutableStateOf(LyricsOverlayService.isRunning) }
    var uniform by remember { mutableStateOf(LyricsOverlayService.uniformMode) }
    var offsetMs by remember { mutableStateOf(LyricsOverlayService.offsetMs) }
    val statusText by LyricsOverlayService.lastDebug.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Live Lyrics Overlay", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Floating, click-through Romanized lyrics over any Android app.",
            style = MaterialTheme.typography.bodyMedium
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onRequestOverlay, modifier = Modifier.weight(1f)) {
                Text(if (hasOverlayPerm()) "Overlay: Granted" else "Grant Overlay")
            }
            OutlinedButton(onClick = onRequestNotif, modifier = Modifier.weight(1f)) {
                Text(if (hasNotifPerm()) "Media Access: OK" else "Grant Media Access")
            }
        }

        Button(
            onClick = {
                if (running) {
                    onStopOverlay()
                    running = false
                } else {
                    onStartOverlay()
                    running = true
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (running) "Stop Live Lyrics" else "Start Live Lyrics")
        }

        OutlinedButton(
            onClick = {
                onToggleFormat()
                uniform = !uniform
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (uniform) "Mode: Uniform Scroll (Tap to switch)" else "Mode: Focus Fade (Tap to switch)")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = {
                    onNudgeOffset(-500L)
                    offsetMs -= 500L
                },
                modifier = Modifier.weight(1f)
            ) { Text("-0.5s") }

            OutlinedButton(
                onClick = {
                    onNudgeOffset(500L)
                    offsetMs += 500L
                },
                modifier = Modifier.weight(1f)
            ) { Text("+0.5s") }
        }

        Text("Current sync offset: ${offsetMs / 1000.0}s", style = MaterialTheme.typography.bodySmall)
        Text("Status: $statusText", style = MaterialTheme.typography.bodySmall)
    }
}
