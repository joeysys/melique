package com.hiwtata.melique.data

import kotlin.random.Random

const val NO_TRACK = -1

data class AlbumSpan(val start: Int, val endExclusive: Int) {
    val last: Int get() = endExclusive - 1
    val size: Int get() = endExclusive - start
}

fun albumSpans(songs: List<Song>): List<AlbumSpan> {
    if (songs.isEmpty()) return emptyList()
    val spans = ArrayList<AlbumSpan>()
    var start = 0
    var key = songs[0].albumKey
    for (i in 1 until songs.size) {
        if (songs[i].albumKey != key) {
            spans.add(AlbumSpan(start, i))
            start = i
            key = songs[i].albumKey
        }
    }
    spans.add(AlbumSpan(start, songs.size))
    return spans
}

fun albumSpanAt(songs: List<Song>, index: Int): AlbumSpan? {
    if (index !in songs.indices) return null
    val key = songs[index].albumKey
    var start = index
    while (start > 0 && songs[start - 1].albumKey == key) start--
    var end = index + 1
    while (end < songs.size && songs[end].albumKey == key) end++
    return AlbumSpan(start, end)
}

fun albumKeysInOrder(songs: List<Song>): List<String> =
    albumSpans(songs).map { songs[it.start].albumKey }

fun shuffledAlbumKeys(keys: List<String>, current: String?, random: Random): List<String> {
    if (keys.size <= 1) return keys
    val head = current?.takeIf { it in keys }
    val rest = if (head == null) keys else keys.filter { it != head }
    val shuffled = rest.shuffled(random)
    return if (head == null) shuffled else listOf(head) + shuffled
}

fun firstIndexOfAlbum(songs: List<Song>, albumKey: String): Int {
    val index = songs.indexOfFirst { it.albumKey == albumKey }
    return if (index < 0) NO_TRACK else index
}

fun lastIndexOfAlbum(songs: List<Song>, albumKey: String): Int {
    val index = songs.indexOfLast { it.albumKey == albumKey }
    return if (index < 0) NO_TRACK else index
}

/** Next/previous song when the queue is grouped by album. */
fun albumNeighbor(
    songs: List<Song>,
    from: Int,
    forward: Boolean,
    albumOrder: List<String>,
    repeatOne: Boolean,
    repeatAll: Boolean,
): Int {
    if (from !in songs.indices) return NO_TRACK
    val span = albumSpanAt(songs, from) ?: return NO_TRACK
    if (forward) {
        if (from < span.last) return from + 1
        if (repeatOne) return span.start
        return albumBoundary(songs, songs[from].albumKey, albumOrder, repeatAll, next = true)
    }
    if (from > span.start) return from - 1
    if (repeatOne) return span.last
    return albumBoundary(songs, songs[from].albumKey, albumOrder, repeatAll, next = false)
}

fun coverStackLayers(albumTrackCount: Int, albumQueue: Boolean): Int {
    if (!albumQueue || albumTrackCount <= 1) return 0
    return minOf(2, albumTrackCount - 1)
}

/**
 * Indices of [songs] in album-order playback sequence, usable as an ExoPlayer
 * ShuffleOrder. Albums listed in [albumOrder] come first (tracks keep queue
 * order inside each album); albums missing from the order keep queue order at
 * the end, and duplicate keys in [albumOrder] are emitted once.
 */
fun albumOrderPermutation(songs: List<Song>, albumOrder: List<String>): IntArray {
    val byAlbum = LinkedHashMap<String, MutableList<Int>>()
    songs.indices.forEach { byAlbum.getOrPut(songs[it].albumKey) { mutableListOf() }.add(it) }
    val out = ArrayList<Int>(songs.size)
    val emitted = HashSet<String>()
    albumOrder.forEach { key ->
        if (emitted.add(key)) byAlbum[key]?.let(out::addAll)
    }
    byAlbum.forEach { (key, indices) -> if (emitted.add(key)) out.addAll(indices) }
    return out.toIntArray()
}

private fun albumBoundary(
    songs: List<Song>,
    currentKey: String,
    albumOrder: List<String>,
    wrap: Boolean,
    next: Boolean,
): Int {
    if (albumOrder.isEmpty()) return NO_TRACK
    val pos = albumOrder.indexOf(currentKey)
    val targetPos = when {
        next && pos >= 0 && pos < albumOrder.lastIndex -> pos + 1
        next && wrap -> 0
        !next && pos > 0 -> pos - 1
        !next && wrap -> albumOrder.lastIndex
        else -> return NO_TRACK
    }
    val key = albumOrder[targetPos]
    return if (next) firstIndexOfAlbum(songs, key) else lastIndexOfAlbum(songs, key)
}
