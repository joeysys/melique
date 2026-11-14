package com.hiwtata.melique.player

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import com.hiwtata.melique.MainActivity
import com.hiwtata.melique.R
import com.hiwtata.melique.data.LibraryStore
import com.hiwtata.melique.data.NO_TRACK
import com.hiwtata.melique.data.PlaySnap
import com.hiwtata.melique.data.SessionState
import com.hiwtata.melique.data.Song
import com.hiwtata.melique.data.albumKeysInOrder
import com.hiwtata.melique.data.albumNeighbor
import com.hiwtata.melique.data.albumOrderPermutation
import com.hiwtata.melique.data.shuffledAlbumKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlaybackEngine(
    context: Context,
    private val store: LibraryStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var suspendPersist = false
    private var lastErrorId: String? = null
    private var ticker: Job? = null
    private var sleepJob: Job? = null
    private val sleep = SleepSchedule()

    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    val session: MediaSession = MediaSession.Builder(appContext, player)
        .setId("sona")
        .setSessionActivity(sessionActivity())
        .build()

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    val queue: StateFlow<List<Song>> = _queue.asStateFlow()

    private val _index = MutableStateFlow(0)
    val index: StateFlow<Int> = _index.asStateFlow()

    private val _title = MutableStateFlow("")
    val queueTitle: StateFlow<String> = _title.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _sleepDeadlineElapsed = MutableStateFlow<Long?>(null)
    val sleepDeadlineElapsed: StateFlow<Long?> = _sleepDeadlineElapsed.asStateFlow()

    private val _sleepUntilTrackEnds = MutableStateFlow(false)
    val sleepUntilTrackEnds: StateFlow<Boolean> = _sleepUntilTrackEnds.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _albumQueue = MutableStateFlow(false)
    val albumQueue: StateFlow<Boolean> = _albumQueue.asStateFlow()
    private var albumOrder: List<String> = emptyList()
    private var correctingAlbumAdvance = false
    private var albumShuffleInstalled = false

    /** Effective album order for the current queue, empty outside album queues. */
    val effectiveAlbumOrder: List<String>
        get() = if (!_albumQueue.value) {
            emptyList()
        } else {
            albumOrder.ifEmpty { albumKeysInOrder(_queue.value) }
        }

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
                if (isPlaying) startTicker() else {
                    ticker?.cancel()
                    publishClock()
                    persist()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val currentId = mediaItem?.mediaId
                if (currentId != null && currentId != lastErrorId) lastErrorId = null
                val automatic = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (correctingAlbumAdvance) {
                    correctingAlbumAdvance = false
                } else if (sleep.onTrackChanged(currentId, automatic)) {
                    player.pause()
                    _events.tryEmit(appContext.getString(R.string.track_ended_paused))
                } else if (_albumQueue.value) {
                    val from = _index.value
                    val actual = player.currentMediaItemIndex
                    // A timeline-adjacent seek (in-app or MediaSession next/previous)
                    // counts as a directional advance; any other jump is accepted.
                    val forward = when {
                        automatic -> true
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> when (actual) {
                            timelineNeighbor(from, forward = true) -> true
                            timelineNeighbor(from, forward = false) -> false
                            else -> null
                        }
                        else -> null
                    }
                    val wanted = forward?.let { wantedAlbumNeighbor(from, it) } ?: C.INDEX_UNSET
                    if (forward != null && actual != from) {
                        if (wanted == C.INDEX_UNSET) {
                            correctingAlbumAdvance = true
                            player.pause()
                            player.seekTo(from, Long.MAX_VALUE)
                            publishSleep()
                            publishClock()
                            persist()
                            return
                        }
                        if (wanted != actual) {
                            correctingAlbumAdvance = true
                            player.seekTo(wanted, 0L)
                            publishSleep()
                            publishClock()
                            persist()
                            return
                        }
                    }
                }
                publishSleep()
                syncIndex()
                publishClock()
                persist()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                publishClock()
                if (playbackState != Player.STATE_ENDED) return
                if (sleep.onPlaybackEnded()) {
                    publishSleep()
                    _events.tryEmit(appContext.getString(R.string.track_ended_paused))
                    return
                }
                if (!_albumQueue.value) return
                val wanted = wantedAlbumNeighbor(_index.value, forward = true)
                if (wanted == C.INDEX_UNSET) return
                ensureService()
                player.seekTo(wanted, 0L)
                player.play()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (_albumQueue.value) {
                    if (shuffleModeEnabled != _shuffleEnabled.value) {
                        _shuffleEnabled.value = shuffleModeEnabled
                        refreshAlbumOrder()
                        applyExoShuffle()
                    }
                } else {
                    _shuffleEnabled.value = shuffleModeEnabled
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (_albumQueue.value) {
                    applyExoRepeat()
                } else {
                    _repeatMode.value = repeatMode
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val id = player.currentMediaItem?.mediaId
                val next = if (_albumQueue.value) {
                    wantedAlbumNeighbor(player.currentMediaItemIndex, forward = true)
                } else {
                    player.currentMediaItemIndex + 1
                }
                if (id != null && id == lastErrorId || next < 0 || next >= player.mediaItemCount) {
                    player.pause()
                    return
                }
                lastErrorId = id
                player.seekTo(next, 0L)
                player.prepare()
                player.play()
            }
        })
    }

    fun currentSong(): Song? = _queue.value.getOrNull(_index.value)

    fun capture(): PlaySnap {
        return PlaySnap(
            songs = _queue.value,
            index = _index.value.coerceAtLeast(0),
            positionMs = safePosition(),
            playWhenReady = player.playWhenReady,
            title = _title.value,
            albumQueue = _albumQueue.value,
        )
    }

    fun playQueue(songs: List<Song>, startIndex: Int, title: String, albumQueue: Boolean = false) {
        if (songs.isEmpty()) return
        restore(
            PlaySnap(
                songs = songs,
                index = startIndex.coerceIn(0, songs.lastIndex),
                positionMs = 0L,
                playWhenReady = true,
                title = title,
                albumQueue = albumQueue,
            ),
            forcePlay = true,
        )
    }

    /** True from [releaseFileHandles] until [restore] publishes the real index. */
    private var replacingItems = false

    fun restore(snap: PlaySnap, forcePlay: Boolean? = null) {
        checkMain()
        val play = forcePlay ?: snap.playWhenReady
        if (play) ensureService()
        suspendPersist = true
        _queue.value = snap.songs
        _title.value = snap.title
        _albumQueue.value = snap.albumQueue
        if (snap.songs.isEmpty()) {
            player.pause()
            player.clearMediaItems()
            _index.value = 0
            _position.value = 0L
            _duration.value = 0L
            _isPlaying.value = false
            albumOrder = emptyList()
            replacingItems = false
            suspendPersist = false
            persist()
            return
        }
        val index = snap.index.coerceIn(0, snap.songs.lastIndex)
        player.setMediaItems(
            snap.songs.map { it.toMediaItem() },
            index,
            snap.positionMs.coerceAtLeast(0L),
        )
        player.prepare()
        _index.value = index
        refreshAlbumOrder()
        applyExoShuffle()
        applyExoRepeat()
        player.playWhenReady = play
        _position.value = snap.positionMs.coerceAtLeast(0L)
        replacingItems = false
        suspendPersist = false
        publishClock()
        persist()
    }

    /** Drop open file handles before a physical move. Logical queue is kept until [restore]. */
    fun releaseFileHandles() {
        checkMain()
        suspendPersist = true
        replacingItems = true
        player.pause()
        player.clearMediaItems()
        _isPlaying.value = false
        suspendPersist = false
    }

    fun insertAfterCurrent(songs: List<Song>) {
        if (songs.isEmpty()) return
        checkMain()
        val updated = _queue.value.toMutableList()
        val at = (_index.value + 1).coerceIn(0, updated.size)
        updated.addAll(at, songs)
        _queue.value = updated
        val items = songs.map { it.toMediaItem() }
        if (player.mediaItemCount == 0) {
            player.setMediaItems(items, 0, 0L)
            player.prepare()
            player.pause()
            _index.value = 0
        } else {
            val playerAt = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
            player.addMediaItems(playerAt, items)
        }
        persist()
        if (_albumQueue.value) {
            refreshAlbumOrder()
            applyExoShuffle()
        }
    }

    fun toggle() {
        if (player.isPlaying) {
            player.pause()
        } else if (player.mediaItemCount > 0) {
            ensureService()
            player.play()
        }
    }

    fun toggleShuffle(): Boolean {
        checkMain()
        val enabled = !_shuffleEnabled.value
        _shuffleEnabled.value = enabled
        if (_albumQueue.value) {
            refreshAlbumOrder()
            applyExoShuffle()
        } else {
            player.shuffleModeEnabled = enabled
        }
        return enabled
    }

    fun cycleRepeat(): Int {
        checkMain()
        val next = when (_repeatMode.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _repeatMode.value = next
        applyExoRepeat()
        return next
    }

    fun neighborIndex(forward: Boolean): Int {
        if (_albumQueue.value) return wantedAlbumNeighbor(_index.value, forward)
        return timelineNeighbor(player.currentMediaItemIndex, forward)
    }

    fun next(): Boolean {
        val next = neighborIndex(true)
        if (next == C.INDEX_UNSET) return false
        ensureService()
        player.seekTo(next, 0L)
        _index.value = next
        publishClock()
        player.play()
        return true
    }

    fun previous(restartIfStarted: Boolean = true) {
        val index = player.currentMediaItemIndex
        if (restartIfStarted && safePosition() > 3_000L && index >= 0) {
            player.seekTo(index, 0L)
            publishClock()
            return
        }
        val previous = neighborIndex(false)
        if (previous == C.INDEX_UNSET) {
            if (index >= 0) player.seekTo(0L)
            publishClock()
            return
        }
        ensureService()
        player.seekTo(previous, 0L)
        _index.value = previous
        publishClock()
        player.play()
    }

    fun jumpTo(index: Int) {
        if (index !in _queue.value.indices) return
        ensureService()
        player.seekTo(index, 0L)
        player.play()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _position.value = clamped
    }

    fun startSleep(durationMs: Long) {
        if (durationMs <= 0L) return
        checkMain()
        sleepJob?.cancel()
        val deadline = sleep.armDuration(SystemClock.elapsedRealtime(), durationMs)
        publishSleep()
        sleepJob = scope.launch {
            delay(durationMs)
            if (sleep.deadlineElapsed != deadline) return@launch
            sleep.clear()
            publishSleep()
            player.pause()
            _events.tryEmit(appContext.getString(R.string.sleep_fired))
        }
    }

    fun sleepUntilThisTrackEnds() {
        checkMain()
        val trackId = player.currentMediaItem?.mediaId ?: return
        sleepJob?.cancel()
        sleep.armTrack(trackId)
        publishSleep()
    }

    fun clearSleep() {
        checkMain()
        sleepJob?.cancel()
        sleepJob = null
        sleep.clear()
        publishSleep()
    }

    fun pause() {
        player.pause()
    }

    fun play() {
        if (player.mediaItemCount == 0) return
        ensureService()
        player.play()
    }

    private fun ensureService() {
        val intent = Intent(appContext, PlaybackService::class.java)
        try {
            appContext.startService(intent)
        } catch (_: IllegalStateException) {
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    private fun sessionActivity(): android.app.PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return android.app.PendingIntent.getActivity(
            appContext,
            0,
            intent,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive && player.isPlaying) {
                publishClock()
                delay(200)
            }
        }
    }

    private fun syncIndex() {
        if (suspendPersist || replacingItems) return
        val index = player.currentMediaItemIndex
        if (index >= 0) _index.value = index
    }

    private fun publishClock() {
        _position.value = safePosition()
        val duration = player.duration
        _duration.value = if (duration == C.TIME_UNSET || duration < 0) 0L else duration
    }

    private fun safePosition(): Long {
        val position = player.currentPosition
        return if (position < 0) 0L else position
    }

    private fun publishSleep() {
        _sleepDeadlineElapsed.value = sleep.deadlineElapsed
        _sleepUntilTrackEnds.value = sleep.trackId != null
    }

    private fun wantedAlbumNeighbor(from: Int, forward: Boolean): Int {
        val order = albumOrder.ifEmpty { albumKeysInOrder(_queue.value) }
        val index = albumNeighbor(
            songs = _queue.value,
            from = from,
            forward = forward,
            albumOrder = order,
            repeatOne = _repeatMode.value == Player.REPEAT_MODE_ONE,
            repeatAll = _repeatMode.value == Player.REPEAT_MODE_ALL,
        )
        return if (index == NO_TRACK) C.INDEX_UNSET else index
    }

    private fun refreshAlbumOrder() {
        val keys = albumKeysInOrder(_queue.value)
        albumOrder = if (_shuffleEnabled.value && _albumQueue.value) {
            shuffledAlbumKeys(keys, currentSong()?.albumKey, kotlin.random.Random)
        } else {
            keys
        }
    }

    /** Where ExoPlayer's timeline (with the installed shuffle order) steps from [from]. */
    private fun timelineNeighbor(from: Int, forward: Boolean): Int {
        val timeline = player.currentTimeline
        if (timeline.isEmpty || from < 0 || from >= timeline.windowCount) return C.INDEX_UNSET
        val mode = if (player.repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        val index = if (forward) {
            timeline.getNextWindowIndex(from, mode, player.shuffleModeEnabled)
        } else {
            timeline.getPreviousWindowIndex(from, mode, player.shuffleModeEnabled)
        }
        return if (index < 0 || index == from) C.INDEX_UNSET else index
    }

    private fun applyExoShuffle() {
        if (_albumQueue.value) {
            val permutation = albumOrderPermutation(_queue.value, albumOrder.ifEmpty { albumKeysInOrder(_queue.value) })
            if (permutation.size == player.mediaItemCount) {
                player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(permutation, 0L))
                albumShuffleInstalled = true
            }
        } else if (albumShuffleInstalled) {
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(player.mediaItemCount))
            albumShuffleInstalled = false
        }
        player.shuffleModeEnabled = _shuffleEnabled.value
    }

    private fun applyExoRepeat() {
        player.repeatMode = when {
            !_albumQueue.value -> _repeatMode.value
            _repeatMode.value == Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun persist() {
        if (suspendPersist) return
        val songs = _queue.value
        store.saveSession(
            SessionState(
                title = _title.value,
                keys = songs.map { it.key },
                index = _index.value,
                positionMs = _position.value,
                albumQueue = _albumQueue.value,
            ),
        )
    }

    private fun checkMain() {
        check(Looper.myLooper() == Looper.getMainLooper())
    }

    private fun Song.toMediaItem(): MediaItem {
        val artwork = if (albumId > 0) {
            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
        } else {
            null
        }
        return MediaItem.Builder()
            .setMediaId(key)
            .setUri(uriString)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(displayArtist(appContext))
                    .setAlbumTitle(displayAlbum(appContext))
                    .setArtworkUri(artwork)
                    .build(),
            )
            .build()
    }
}
