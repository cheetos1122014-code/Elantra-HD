package com.cardash.elantra

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService

data class TrackInfo(
    val appName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val albumArt: Bitmap?
)

class MediaNotificationListener : NotificationListenerService() {

    companion object {
        var instance: MediaNotificationListener? = null
        var onTrackChanged: ((TrackInfo) -> Unit)? = null

        fun getActiveController(context: Context): MediaController? {
            return try {
                val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val component = ComponentName(context, MediaNotificationListener::class.java)
                val controllers = mgr.getActiveSessions(component)
                controllers.firstOrNull { it.packageName.contains("anghami", ignoreCase = true) }
                    ?: controllers.firstOrNull()
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            }
        }

        fun fetchCurrentTrack(context: Context): TrackInfo {
            val ctrl = getActiveController(context)
                ?: return TrackInfo("Anghami", "No Track Playing", "Open Anghami & press Play", false, null)
            val meta = ctrl.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Playing..."
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
            val appLabel = if (ctrl.packageName.contains("anghami", true)) "Anghami" else "Music"
            return TrackInfo(appLabel, title, artist, playing, art)
        }

        fun togglePlayPause(context: Context) {
            val ctrl = getActiveController(context) ?: return
            val state = ctrl.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
        }

        fun next(context: Context) {
            getActiveController(context)?.transportControls?.skipToNext()
        }

        fun prev(context: Context) {
            getActiveController(context)?.transportControls?.skipToPrevious()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        onTrackChanged?.invoke(fetchCurrentTrack(this))
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        instance = null
    }
}
