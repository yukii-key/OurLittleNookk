package com.codetrio.spatialflow.nook

import android.os.SystemClock
import com.codetrio.spatialflow.viewmodel.PlayerSharedViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Watches the music player and tells the Nook what's playing, so your person can see it
 * (and join in at the same spot in the song).
 * This is what the web version could not do: the app itself plays the music, so it knows.
 */
object NowPlayingSync {

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope, nook: NookViewModel, player: PlayerSharedViewModel) {
        scope.launch {
            combine(player.currentSong, player.isPlaying) { song, playing -> song to playing }
                .distinctUntilChanged()
                // Skipping through tracks quickly only posts the song you land on.
                .debounce(1500)
                .collect { (song, playing) ->
                    nook.publishNowPlaying(
                        title = song?.title,
                        artist = song?.artist,
                        videoId = song?.videoId,
                        playing = playing,
                        // Read after the debounce so it matches the moment we actually publish.
                        positionMs = player.currentPosition.value.toLong()
                    )
                }
        }

        // If you scrub to another spot in the same song, tell your person so a later "join" lands
        // in the right place. A normal tick forward never counts as a jump.
        scope.launch {
            var lastPos = 0L
            var lastAt = 0L
            var lastSongId: Long? = null
            player.currentPosition.collect { raw ->
                val pos = raw.toLong()
                val now = SystemClock.elapsedRealtime()
                val song = player.currentSong.value
                if (song != null && song.id == lastSongId && lastAt != 0L) {
                    val expected = lastPos + if (player.isPlaying.value) now - lastAt else 0L
                    if (abs(pos - expected) > 4000L) {
                        nook.publishNowPlaying(
                            title = song.title,
                            artist = song.artist,
                            videoId = song.videoId,
                            playing = player.isPlaying.value,
                            positionMs = pos,
                            force = true
                        )
                    }
                }
                lastSongId = song?.id
                lastPos = pos
                lastAt = now
            }
        }
    }
}
