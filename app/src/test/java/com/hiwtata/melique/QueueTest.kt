package com.hiwtata.melique

import com.hiwtata.melique.data.Disposition
import com.hiwtata.melique.data.NO_TRACK
import com.hiwtata.melique.data.PlaySnap
import com.hiwtata.melique.data.QueueBuilder
import com.hiwtata.melique.data.QueueMode
import com.hiwtata.melique.data.Song
import com.hiwtata.melique.data.albumKeysInOrder
import com.hiwtata.melique.data.albumNeighbor
import com.hiwtata.melique.data.albumOrderPermutation
import com.hiwtata.melique.data.albumSpanAt
import com.hiwtata.melique.data.coverStackLayers
import com.hiwtata.melique.data.keepingLivePlayback
import com.hiwtata.melique.data.removing
import com.hiwtata.melique.data.shuffledAlbumKeys
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueTest {
    @Test
    fun albumShuffleKeepsTrackOrderInsideEachAlbum() {
        val songs = listOf(
            song("a2", "A", track = 2),
            song("b1", "B", track = 1),
            song("a1", "A", track = 1),
            song("b2", "B", track = 2),
        )
        val once = QueueBuilder.albumShuffle(songs, Random(7))
        val twice = QueueBuilder.albumShuffle(songs, Random(7))
        assertEquals(once.map { it.key }, twice.map { it.key })
        assertEquals(listOf("a1", "a2"), once.filter { it.albumKey == "A" }.map { it.key })
        assertEquals(listOf("b1", "b2"), once.filter { it.albumKey == "B" }.map { it.key })
    }

    @Test
    fun stateFilterDropsOtherMarksBeforeShufflingSongs() {
        val songs = listOf(song("keep"), song("pending"), song("plain"))
        val marks = mapOf("keep" to Disposition.KEEP, "pending" to Disposition.PENDING)
        val queue = QueueBuilder.build(
            songs,
            marks,
            allow = setOf(Disposition.NONE, Disposition.PENDING),
            mode = QueueMode.SONG_SHUFFLE,
            random = Random(1),
        )
        assertEquals(setOf("pending", "plain"), queue.map { it.key }.toSet())
        assertTrue("keep" !in queue.map { it.key })
    }

    @Test
    fun removingCurrentSongAdvancesAndRemovingTheTailStops() {
        val songs = listOf(song("a"), song("b"), song("c"))
        val playingB = PlaySnap(songs, index = 1, positionMs = 12_000, playWhenReady = true, title = "Queue")
        val advanced = playingB.removing(setOf("b"))
        assertEquals(listOf("a", "c"), advanced.songs.map { it.key })
        assertEquals(1, advanced.index)
        assertEquals(0L, advanced.positionMs)
        assertTrue(advanced.playWhenReady)

        val atEnd = PlaySnap(songs, index = 2, positionMs = 4, playWhenReady = true, title = "Queue")
        val stopped = atEnd.removing(setOf("c"))
        assertEquals(listOf("a", "b"), stopped.songs.map { it.key })
        assertEquals(false, stopped.playWhenReady)
    }

    @Test
    fun removingASongThatIsNotCurrentKeepsThePlace() {
        val songs = listOf(song("a"), song("b"), song("c"))
        val snap = PlaySnap(songs, index = 2, positionMs = 8_000, playWhenReady = true, title = "Queue")
        val next = snap.removing(setOf("a"))
        assertEquals("c", next.songs[next.index].key)
        assertEquals(8_000L, next.positionMs)
        assertTrue(next.playWhenReady)
    }

    @Test
    fun keepingLivePlaybackFollowsTheSongThatIsActuallyPlaying() {
        val original = PlaySnap(
            songs = listOf(song("a"), song("d"), song("n"), song("c")),
            index = 1,
            positionMs = 9_000,
            playWhenReady = true,
            title = "Queue",
        )
        val live = PlaySnap(
            songs = listOf(song("a"), song("n"), song("c")),
            index = 1,
            positionMs = 4_500,
            playWhenReady = false,
            title = "Queue",
        )
        val restored = original.keepingLivePlayback(live)
        assertEquals(listOf("a", "d", "n", "c"), restored.songs.map { it.key })
        assertEquals(2, restored.index)
        assertEquals(4_500L, restored.positionMs)
        assertEquals(false, restored.playWhenReady)
    }

    @Test
    fun keepingLivePlaybackKeepsTheSnapshotWhenTheLiveQueueIsEmpty() {
        val original = PlaySnap(
            songs = listOf(song("a"), song("b")),
            index = 1,
            positionMs = 3_000,
            playWhenReady = true,
            title = "Queue",
        )
        val live = PlaySnap(emptyList(), index = 0, positionMs = 0L, playWhenReady = false, title = "Queue")
        val restored = original.keepingLivePlayback(live)
        assertEquals(original, restored)
    }

    @Test
    fun keepingLivePlaybackFallsBackToTheSnapshotIndexWhenTheSongIsGone() {
        val original = PlaySnap(
            songs = listOf(song("a"), song("b")),
            index = 0,
            positionMs = 1_000,
            playWhenReady = true,
            title = "Queue",
        )
        val live = PlaySnap(
            songs = listOf(song("z")),
            index = 0,
            positionMs = 2_200,
            playWhenReady = false,
            title = "Queue",
        )
        val restored = original.keepingLivePlayback(live)
        assertEquals(0, restored.index)
        assertEquals(2_200L, restored.positionMs)
        assertEquals(false, restored.playWhenReady)
    }

    @Test
    fun albumSpanCoversContiguousTracks() {
        val songs = listOf(
            song("a1", "A", 1),
            song("a2", "A", 2),
            song("b1", "B", 1),
        )
        val span = albumSpanAt(songs, 1)!!
        assertEquals(0, span.start)
        assertEquals(2, span.endExclusive)
        assertEquals(2, span.size)
        assertEquals(listOf("A", "B"), albumKeysInOrder(songs))
    }

    @Test
    fun albumNeighborStaysInsideAlbumUntilTheLastTrack() {
        val songs = listOf(
            song("a1", "A", 1),
            song("a2", "A", 2),
            song("b1", "B", 1),
            song("b2", "B", 2),
        )
        val order = listOf("A", "B")
        assertEquals(1, albumNeighbor(songs, 0, forward = true, order, repeatOne = false, repeatAll = false))
        assertEquals(2, albumNeighbor(songs, 1, forward = true, order, repeatOne = false, repeatAll = false))
        assertEquals(0, albumNeighbor(songs, 1, forward = false, order, repeatOne = false, repeatAll = false))
        assertEquals(NO_TRACK, albumNeighbor(songs, 3, forward = true, order, repeatOne = false, repeatAll = false))
    }

    @Test
    fun albumRepeatOneLoopsTheCurrentAlbum() {
        val songs = listOf(
            song("a1", "A", 1),
            song("a2", "A", 2),
            song("b1", "B", 1),
        )
        val order = listOf("A", "B")
        assertEquals(0, albumNeighbor(songs, 1, forward = true, order, repeatOne = true, repeatAll = false))
        assertEquals(1, albumNeighbor(songs, 0, forward = false, order, repeatOne = true, repeatAll = false))
    }

    @Test
    fun albumRepeatAllWrapsToTheFirstAlbum() {
        val songs = listOf(
            song("a1", "A", 1),
            song("b1", "B", 1),
        )
        val order = listOf("A", "B")
        assertEquals(0, albumNeighbor(songs, 1, forward = true, order, repeatOne = false, repeatAll = true))
        assertEquals(1, albumNeighbor(songs, 0, forward = false, order, repeatOne = false, repeatAll = true))
    }

    @Test
    fun shuffledAlbumKeysKeepTheCurrentAlbumFirst() {
        val keys = listOf("A", "B", "C")
        val shuffled = shuffledAlbumKeys(keys, current = "B", random = Random(4))
        assertEquals("B", shuffled.first())
        assertEquals(setOf("A", "B", "C"), shuffled.toSet())
    }

    @Test
    fun albumOrderPermutationGroupsAlbumsInGivenOrder() {
        val songs = listOf(
            song("a1", "A", 1),
            song("a2", "A", 2),
            song("b1", "B", 1),
            song("c1", "C", 1),
        )
        assertArrayEquals(
            intArrayOf(2, 0, 1, 3),
            albumOrderPermutation(songs, listOf("B", "A", "C")),
        )
        assertArrayEquals(
            intArrayOf(0, 1, 2, 3),
            albumOrderPermutation(songs, emptyList()),
        )
    }

    @Test
    fun albumOrderPermutationToleratesDuplicatesAndMissingKeys() {
        val songs = listOf(song("a1", "A", 1), song("b1", "B", 1), song("c1", "C", 1))
        assertArrayEquals(
            intArrayOf(1, 0, 2),
            albumOrderPermutation(songs, listOf("B", "A", "B")),
        )
        assertArrayEquals(
            intArrayOf(1, 0, 2),
            albumOrderPermutation(songs, listOf("B", "X", "A")),
        )
    }

    @Test
    fun removingCurrentInAlbumQueueFollowsAlbumOrder() {
        val songs = listOf(
            song("a1", "A", 1),
            song("a2", "A", 2),
            song("b1", "B", 1),
            song("c1", "C", 1),
        )
        val snap = PlaySnap(
            songs, index = 0, positionMs = 3_000, playWhenReady = true,
            title = "Queue", albumQueue = true,
        )
        val next = snap.removing(setOf("a1", "a2"), albumOrder = listOf("A", "C", "B"))
        assertEquals("c1", next.songs[next.index].key)
        assertTrue(next.playWhenReady)
    }

    @Test
    fun removingLastAlbumInOrderStopsPlayback() {
        val songs = listOf(song("a1", "A", 1), song("b1", "B", 1))
        val snap = PlaySnap(
            songs, index = 1, positionMs = 0, playWhenReady = true,
            title = "Queue", albumQueue = true,
        )
        val next = snap.removing(setOf("b1"), albumOrder = listOf("A", "B"))
        assertEquals(false, next.playWhenReady)
    }

    @Test
    fun coverStackOnlyInAlbumQueueWithMultipleTracks() {
        assertEquals(0, coverStackLayers(albumTrackCount = 4, albumQueue = false))
        assertEquals(0, coverStackLayers(albumTrackCount = 1, albumQueue = true))
        assertEquals(1, coverStackLayers(albumTrackCount = 2, albumQueue = true))
        assertEquals(2, coverStackLayers(albumTrackCount = 5, albumQueue = true))
    }

    private fun song(key: String, albumKey: String = key, track: Int = 1) = Song(
        id = key.hashCode().toLong(),
        key = key,
        title = key,
        artist = "artist",
        album = albumKey,
        albumKey = albumKey,
        albumId = 1,
        durationMs = 180_000,
        track = track,
        disc = 1,
        uriString = "content://test/$key",
        path = "/music/$key.mp3",
    )
}
