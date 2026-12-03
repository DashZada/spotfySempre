package br.davi.spotifysempre

import android.content.ComponentName
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

/**
 * Serviço que o Android mantém vivo (por causa do acesso às notificações).
 * Toda a lógica fica aqui.
 */
class KeepAliveListener : NotificationListenerService() {

    private val spotifyPkg = "com.spotify.music"
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var am: AudioManager
    private lateinit var msm: MediaSessionManager
    private lateinit var comp: ComponentName
    private var registered = false

    private var interrupted = false   // Spotify parou por causa de outro áudio
    private var activeCount = 0       // quantos players de áudio estão ativos no celular

    private val evalRunnable = Runnable { evaluate() }
    private val resumeRunnable = Runnable { resumeIfNeeded() }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { scheduleEval() }

    private val playbackCb = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            activeCount = configs?.size ?: 0
            scheduleEval()
        }
    }

    private val deviceCb = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (!enabled()) return
            val removedHeadphone = removedDevices?.any { isHeadphone(it) } == true
            if (removedHeadphone && !hasHeadphones()) onHeadphonesGone()
        }

        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            // O Android já guarda o volume do fone separado do alto-falante.
        }
    }

    override fun onListenerConnected() {
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        comp = ComponentName(this, KeepAliveListener::class.java)
        am.registerAudioDeviceCallback(deviceCb, handler)
        am.registerAudioPlaybackCallback(playbackCb, handler)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, comp, handler)
        } catch (e: SecurityException) {
        }
        registered = true
    }

    override fun onListenerDisconnected() {
        unregister()
        try {
            requestRebind(ComponentName(this, KeepAliveListener::class.java))
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        unregister()
        super.onDestroy()
    }

    private fun unregister() {
        if (!registered) return
        registered = false
        handler.removeCallbacksAndMessages(null)
        try {
            am.unregisterAudioDeviceCallback(deviceCb)
            am.unregisterAudioPlaybackCallback(playbackCb)
            msm.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) {
        }
    }

    private fun enabled() =
        getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("on", true)

    private fun muteEnabled() =
        getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("mute", true)

    // ---------- fone ----------

    private fun isHeadphone(d: AudioDeviceInfo): Boolean {
        val t = d.type
        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            t == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            t == AudioDeviceInfo.TYPE_USB_HEADSET
        ) return true
        if (Build.VERSION.SDK_INT >= 28 && t == AudioDeviceInfo.TYPE_HEARING_AID) return true
        if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET) return true
        return false
    }

    private fun hasHeadphones() =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isHeadphone(it) }

    private fun muteSpeaker() {
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        } catch (e: SecurityException) {
        }
    }

    private fun onHeadphonesGone() {
        // O Android troca a saída de áudio com um pequeno atraso, então repete.
        if (muteEnabled()) handler.postDelayed({ muteSpeaker() }, 300)
        handler.postDelayed({ play() }, 900)
        if (muteEnabled()) handler.postDelayed({ muteSpeaker() }, 2000)
    }

    // ---------- Spotify ----------

    private fun spotifyController(): MediaController? = try {
        msm.getActiveSessions(comp).firstOrNull { it.packageName == spotifyPkg }
    } catch (e: SecurityException) {
        null
    }

    private fun isSpotifyPlaying(): Boolean {
        val s = spotifyController()?.playbackState?.state
        return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
    }

    private fun play() {
        if (!enabled()) return
        val c = spotifyController()
        if (c != null) {
            c.transportControls.play()
        } else {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
    }

    // ---------- outro áudio tomou o lugar ----------

    private fun scheduleEval() {
        handler.removeCallbacks(evalRunnable)
        handler.postDelayed(evalRunnable, 1200)
    }

    private fun evaluate() {
        if (!enabled()) return
        val playing = isSpotifyPlaying()
        if (playing) {
            interrupted = false
            handler.removeCallbacks(resumeRunnable)
            return
        }
        val others = activeCount // Spotify parado: tudo que está ativo é de outro app
        if (others > 0) {
            interrupted = true
            handler.removeCallbacks(resumeRunnable)
        } else if (interrupted) {
            handler.removeCallbacks(resumeRunnable)
            handler.postDelayed(resumeRunnable, 1500)
        }
    }

    private fun resumeIfNeeded() {
        if (!enabled() || isSpotifyPlaying()) return
        if (!hasHeadphones() && muteEnabled()) muteSpeaker()
        play()
        interrupted = false
    }
}
