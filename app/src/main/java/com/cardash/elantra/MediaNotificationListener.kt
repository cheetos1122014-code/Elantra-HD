package com.cardash.elantra

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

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

        fun getActiveController(context: Context): MediaController? {
            return try {
                val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val component = ComponentName(context, MediaNotificationListener::class.java)
                val controllers = mgr.getActiveSessions(component)
                controllers.firstOrNull { it.packageName.contains("anghami", ignoreCase = true) }
                    ?: controllers.firstOrNull()
            } catch (_: Exception) {
                null
            }
        }

        fun fetchCurrentTrack(context: Context): TrackInfo {
            val ctrl = getActiveController(context)
                ?: return TrackInfo("Anghami", "Ready to Play", "Tap ▶ or Anghami icon", false, null)
            val meta = ctrl.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Playing..."
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            val playing = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
            val appLabel = if (ctrl.packageName.contains("anghami", true)) "Anghami" else "Music"
            return TrackInfo(appLabel, title, artist, playing, art)
        }

        fun togglePlayPause(context: Context): Boolean {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                val state = ctrl.playbackState?.state
                if (state == PlaybackState.STATE_PLAYING) {
                    ctrl.transportControls.pause()
                } else {
                    ctrl.transportControls.play()
                }
                return true
            }
            // Send background media play key without opening Anghami UI
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
            val angPkg = AppHelper.anghamiPackage(context)
            if (angPkg != null) {
                val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage(angPkg)
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
                }
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage(angPkg)
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
                }
                try {
                    context.sendBroadcast(down)
                    context.sendBroadcast(up)
                } catch (_: Exception) {}
            }
            return false
        }

        fun next(context: Context) {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                ctrl.transportControls.skipToNext()
            } else {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val now = SystemClock.uptimeMillis()
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, 0))
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT, 0))
            }
        }


        fun seekBy(context: Context, deltaMs: Long) {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                val state = ctrl.playbackState
                if (state != null && state.position >= 0L) {
                    val target = (state.position + deltaMs).coerceAtLeast(0L)
                    ctrl.transportControls.seekTo(target)
                    return
                }
                if (deltaMs > 0L) ctrl.transportControls.fastForward()
                else ctrl.transportControls.rewind()
            } else {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val now = SystemClock.uptimeMillis()
                val code = if (deltaMs > 0L) KeyEvent.KEYCODE_MEDIA_FAST_FORWARD else KeyEvent.KEYCODE_MEDIA_REWIND
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            }
        }

        fun prev(context: Context) {
            val ctrl = getActiveController(context)
            if (ctrl != null) {
                ctrl.transportControls.skipToPrevious()
            } else {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val now = SystemClock.uptimeMillis()
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 0))
                audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 0))
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        instance = null
    }
}
