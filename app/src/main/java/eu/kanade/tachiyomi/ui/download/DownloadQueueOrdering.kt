package eu.kanade.tachiyomi.ui.download

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.data.download.model.Download
import kotlinx.collections.immutable.ImmutableList

/**
 * Where a row or a group should go in the download queue.
 */
enum class QueueMove { UP, DOWN, TOP, BOTTOM }

/**
 * Rows of the download queue screen that share a series, a source, or (when not grouped) the whole queue.
 */
@Immutable
data class DownloadQueueGroup(
    /** Stable lazy list key, e.g. "series-42". */
    val key: String,
    val title: String,
    val subtitle: String?,
    /** Set when the group is one series, so the header can open it. */
    val mangaId: Long?,
    val downloads: ImmutableList<Download>,
)

/**
 * Returns a copy of this list with the element at [index] moved by [move]. Moving past either end does nothing.
 */
fun <T> List<T>.moved(index: Int, move: QueueMove): List<T> {
    if (index !in indices) return this
    val target = when (move) {
        QueueMove.UP -> index - 1
        QueueMove.DOWN -> index + 1
        QueueMove.TOP -> 0
        QueueMove.BOTTOM -> lastIndex
    }.coerceIn(0, lastIndex)
    if (target == index) return this
    return toMutableList().apply { add(target, removeAt(index)) }
}

/**
 * Moves every element matching [predicate] to the start (or the end) of the list. Both parts keep their
 * relative order, so moving three chapters to the top keeps them in the order they were in.
 */
inline fun <T> List<T>.movedToEdge(toTop: Boolean, predicate: (T) -> Boolean): List<T> {
    val (selected, others) = partition(predicate)
    return if (toTop) selected + others else others + selected
}

/**
 * Splits [items] into groups by [keyOf], ordered by where each key first appears. This matches how the
 * downloader picks work: it walks the queue from the top, so the first group holds the highest priority row.
 */
inline fun <T, K> groupInQueueOrder(items: List<T>, keyOf: (T) -> K): List<Pair<K, List<T>>> =
    items.groupBy(keyOf).toList()
