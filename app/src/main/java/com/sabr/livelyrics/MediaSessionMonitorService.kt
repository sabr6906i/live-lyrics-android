package com.sabr.livelyrics

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MediaSessionMonitorService : NotificationListenerService() {

    companion object {
        private val _currentTrack = MutableStateFlow<TrackInfo?>(null)
        val currentTrack: StateFlow<TrackInfo?> = _currentTrack

        fun refreshFromManager(context: Context) {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val comp = ComponentName(context, MediaSessionMonitorService::class.java)
            val controllers = runCatching { msm.getActiveSessions(comp) }.getOrNull().orEmpty()
            val active = controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: controllers.firstOrNull()
            updateFromController(active)
        }

        private fun updateFromController(controller: MediaController?) {
            if (controller == null) {
                _currentTrack.value = null
                return
            }
            val meta = controller.metadata
            val title = (meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: meta?.description?.title?.toString())?.trim().orEmpty()
            val artist = (meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?: meta?.description?.subtitle?.toString())?.trim().orEmpty()
            val prev = _currentTrack.value
            if (prev?.title != title || prev.artist != artist) {
                Log.d("LiveLyrics", "Track changed: title='$title' artist='$artist' state=${controller.playbackState?.state}")
            }
            if (title.isBlank()) return
            val state = controller.playbackState
            _currentTrack.value = TrackInfo(
                title = title,
                artist = artist,
                positionMs = state?.position ?: 0L,
                isPlaying = state?.state == PlaybackState.STATE_PLAYING,
                updatedAtElapsedMs = SystemClock.elapsedRealtime()
            )
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        refreshFromManager(this)
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        refreshFromManager(this)
    }
}
