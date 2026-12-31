package eu.kanade.presentation.download

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.download.DownloadQueueGroup
import eu.kanade.tachiyomi.ui.download.QueueMove
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Everything a row or a group header of the download queue can ask for.
 */
@Stable
interface DownloadQueueActions {
    /** A drag and drop finished; rows only move inside their own group. */
    fun onReorder(groups: List<DownloadQueueGroup>)
    fun onMove(download: Download, move: QueueMove)
    fun onMoveGroup(group: DownloadQueueGroup, move: QueueMove)
    fun onTogglePause(download: Download)
    fun onToggleGroupPause(group: DownloadQueueGroup)
    fun onCancel(download: Download)
    fun onCancelGroup(group: DownloadQueueGroup)
    fun onShowManga(mangaId: Long)
    fun onToggleSelection(download: Download)
    fun onToggleGroupSelection(group: DownloadQueueGroup)
}

/**
 * The download queue as a Compose list: optional group headers (series or source), rows that can be paused,
 * moved, selected and dragged within their group.
 */
@Composable
fun DownloadQueueContent(
    groups: ImmutableList<DownloadQueueGroup>,
    showHeaders: Boolean,
    pausedChapterIds: Set<Long>,
    selection: Set<Long>,
    lazyListState: LazyListState,
    contentPadding: PaddingValues,
    actions: DownloadQueueActions,
    modifier: Modifier = Modifier,
) {
    // Local copy so a drag can move rows before the queue itself is updated
    val groupsState = remember { groups.toMutableStateList() }
    val reorderableState = rememberReorderableLazyListState(lazyListState, contentPadding) { from, to ->
        val fromKey = from.key as? String
        val toKey = to.key as? String
        if (fromKey != null && toKey != null && fromKey.startsWith(ROW_KEY) && toKey.startsWith(ROW_KEY)) {
            val groupIndex = groupsState.indexOfFirst { group -> group.downloads.any { it.rowKey == fromKey } }
            if (groupIndex != -1) {
                val group = groupsState[groupIndex]
                val fromIndex = group.downloads.indexOfFirst { it.rowKey == fromKey }
                val toIndex = group.downloads.indexOfFirst { it.rowKey == toKey }
                // A row can't be dropped into another group
                if (toIndex != -1) {
                    val reordered = group.downloads.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                    groupsState[groupIndex] = group.copy(downloads = reordered.toImmutableList())
                }
            }
        }
    }

    LaunchedEffect(groups) {
        if (!reorderableState.isAnyItemDragging) {
            groupsState.clear()
            groupsState.addAll(groups)
        }
    }

    val selectionMode = selection.isNotEmpty()
    val onDragStopped = { actions.onReorder(groupsState.toList()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = lazyListState,
        contentPadding = contentPadding,
    ) {
        groupsState.forEachIndexed { groupIndex, group ->
            if (showHeaders) {
                item(key = group.key, contentType = "header") {
                    DownloadQueueGroupHeader(
                        group = group,
                        pausedCount = group.downloads.count { it.chapter.id in pausedChapterIds },
                        selectionMode = selectionMode,
                        canMoveUp = groupIndex > 0,
                        canMoveDown = groupIndex < groupsState.lastIndex,
                        actions = actions,
                    )
                }
            }
            itemsIndexed(
                items = group.downloads,
                key = { _, download -> download.rowKey },
                contentType = { _, _ -> "row" },
            ) { index, download ->
                ReorderableItem(reorderableState, key = download.rowKey) { isDragging ->
                    DownloadQueueRow(
                        download = download,
                        showMangaTitle = group.mangaId == null,
                        isPaused = download.chapter.id in pausedChapterIds,
                        isSelected = download.chapter.id in selection,
                        selectionMode = selectionMode,
                        isDragging = isDragging,
                        canMoveUp = index > 0,
                        canMoveDown = index < group.downloads.lastIndex,
                        onDragStopped = onDragStopped,
                        actions = actions,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadQueueGroupHeader(
    group: DownloadQueueGroup,
    pausedCount: Int,
    selectionMode: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actions: DownloadQueueActions,
) {
    val allPaused = pausedCount == group.downloads.size
    val chapterCount = group.downloads.size
    val details = listOfNotNull(
        group.subtitle,
        pluralStringResource(MR.plurals.manga_num_chapters, count = chapterCount, chapterCount),
        pausedCount.takeIf { it > 0 }?.let { stringResource(KMR.strings.download_queue_paused_count, it) },
    ).joinToString(" • ")

    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (selectionMode) actions.onToggleGroupSelection(group) },
                    onLongClick = { actions.onToggleGroupSelection(group) },
                )
                .padding(
                    start = MaterialTheme.padding.medium,
                    top = MaterialTheme.padding.small,
                    bottom = MaterialTheme.padding.extraSmall,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = details,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { actions.onToggleGroupPause(group) }, enabled = !selectionMode) {
                Icon(
                    imageVector = if (allPaused) Icons.Filled.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = stringResource(
                        if (allPaused) KMR.strings.download_queue_resume_group else KMR.strings.download_queue_pause_group,
                    ),
                )
            }
            OverflowMenu(enabled = !selectionMode) { close ->
                if (canMoveUp) {
                    QueueMenuItem(KMR.strings.download_queue_move_group_up) {
                        close()
                        actions.onMoveGroup(group, QueueMove.UP)
                    }
                    QueueMenuItem(KMR.strings.download_queue_move_group_to_top) {
                        close()
                        actions.onMoveGroup(group, QueueMove.TOP)
                    }
                }
                if (canMoveDown) {
                    QueueMenuItem(KMR.strings.download_queue_move_group_down) {
                        close()
                        actions.onMoveGroup(group, QueueMove.DOWN)
                    }
                    QueueMenuItem(KMR.strings.download_queue_move_group_to_bottom) {
                        close()
                        actions.onMoveGroup(group, QueueMove.BOTTOM)
                    }
                }
                QueueMenuItem(KMR.strings.download_queue_select_group) {
                    close()
                    actions.onToggleGroupSelection(group)
                }
                group.mangaId?.let { mangaId ->
                    QueueMenuItem(MR.strings.action_show_manga) {
                        close()
                        actions.onShowManga(mangaId)
                    }
                }
                QueueMenuItem(KMR.strings.download_queue_cancel_group) {
                    close()
                    actions.onCancelGroup(group)
                }
            }
        }
    }
}

@Composable
private fun ReorderableCollectionItemScope.DownloadQueueRow(
    download: Download,
    showMangaTitle: Boolean,
    isPaused: Boolean,
    isSelected: Boolean,
    selectionMode: Boolean,
    isDragging: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDragStopped: () -> Unit,
    actions: DownloadQueueActions,
) {
    val status by download.statusFlow.collectAsState()
    val progress by download.progressFlow.collectAsState(initial = 0)
    val animatedProgress by animateFloatAsState(progress / 100f, label = "progress")

    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        isDragging -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.background
    }
    val statusText = when {
        isPaused -> stringResource(MR.strings.chapter_paused)
        status == Download.State.ERROR -> stringResource(MR.strings.chapter_error)
        status == Download.State.DOWNLOADING ->
            download.pages
                ?.let { pages -> stringResource(MR.strings.chapter_downloading_progress, download.downloadedImages, pages.size) }
                ?: stringResource(KMR.strings.download_queue_downloading)
        else -> stringResource(KMR.strings.download_queue_waiting)
    }
    val statusColor = when {
        isPaused -> MaterialTheme.colorScheme.tertiary
        status == Download.State.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = containerColor,
        shadowElevation = if (isDragging) 4.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (selectionMode) actions.onToggleSelection(download) },
                    onLongClick = { actions.onToggleSelection(download) },
                )
                .padding(horizontal = MaterialTheme.padding.extraSmall),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.DragHandle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .then(if (selectionMode) Modifier else Modifier.draggableHandle(onDragStopped = onDragStopped))
                    .padding(MaterialTheme.padding.small),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = MaterialTheme.padding.small)
                    .alpha(if (isPaused) 0.6f else 1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (showMangaTitle) {
                    Text(
                        text = download.manga.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = download.chapter.name,
                    style = if (showMangaTitle) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusText,
                    color = statusColor,
                    style = MaterialTheme.typography.labelSmall,
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                )
            }
            IconButton(onClick = { actions.onTogglePause(download) }, enabled = !selectionMode) {
                Icon(
                    imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = stringResource(if (isPaused) MR.strings.action_resume else MR.strings.action_pause),
                )
            }
            OverflowMenu(enabled = !selectionMode) { close ->
                if (canMoveUp) {
                    QueueMenuItem(KMR.strings.action_move_up) {
                        close()
                        actions.onMove(download, QueueMove.UP)
                    }
                    QueueMenuItem(MR.strings.action_move_to_top) {
                        close()
                        actions.onMove(download, QueueMove.TOP)
                    }
                }
                if (canMoveDown) {
                    QueueMenuItem(KMR.strings.action_move_down) {
                        close()
                        actions.onMove(download, QueueMove.DOWN)
                    }
                    QueueMenuItem(MR.strings.action_move_to_bottom) {
                        close()
                        actions.onMove(download, QueueMove.BOTTOM)
                    }
                }
                QueueMenuItem(MR.strings.action_show_manga) {
                    close()
                    actions.onShowManga(download.manga.id)
                }
                QueueMenuItem(MR.strings.action_cancel) {
                    close()
                    actions.onCancel(download)
                }
            }
        }
    }
}

/**
 * A "more" button whose menu [content] gets a function to close the menu.
 */
@Composable
private fun OverflowMenu(
    enabled: Boolean,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = stringResource(MR.strings.action_menu),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            content { expanded = false }
        }
    }
}

@Composable
private fun QueueMenuItem(text: StringResource, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text = stringResource(text)) },
        onClick = onClick,
    )
}

private const val ROW_KEY = "download-"
private val Download.rowKey get() = "$ROW_KEY${chapter.id}"
