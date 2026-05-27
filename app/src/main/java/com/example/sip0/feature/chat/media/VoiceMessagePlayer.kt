package com.example.sip0.feature.chat.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

class VoiceMessagePlayer(context: Context) {
    private val player = ExoPlayer.Builder(context.applicationContext).build()
    private var currentId: String? = null
    var onPlaybackEnded: ((String) -> Unit)? = null

    init {
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    val id = currentId ?: return
                    if (playbackState == Player.STATE_ENDED) {
                        currentId = null
                        onPlaybackEnded?.invoke(id)
                    }
                }
            }
        )
    }

    fun playingId(): String? = currentId.takeIf { player.isPlaying }

    fun toggle(messageId: String, file: File, onStarted: () -> Unit) {
        if (currentId == messageId && player.isPlaying) {
            player.pause()
            return
        }
        player.stop()
        currentId = messageId
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.play()
        onStarted()
    }

    fun release() {
        player.release()
        currentId = null
    }
}
