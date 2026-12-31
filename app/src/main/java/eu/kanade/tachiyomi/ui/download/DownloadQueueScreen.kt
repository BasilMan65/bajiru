package eu.kanade.tachiyomi.ui.download

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.components.NestedMenuItem
import eu.kanade.presentation.download.DownloadQueueActions
import eu.kanade.presentation.download.DownloadQueueContent
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.download.model.Download
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.domain.download.model.DownloadQueueGrouping
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen

object DownloadQueueScreen : Screen() {
    @Suppress("unused")
    private fun readResolve(): Any = DownloadQueueScreen

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            DownloadQueueScreenModel(
                // KMK -->
                navigator = navigator,
                // KMK <--
            )
        }
        // KMK -->
        // The Compose list replaced the RecyclerView (DownloadAdapter) that used screenModel.state
        val groups by screenModel.groups.collectAsState()
        val grouping by screenModel.grouping.collectAsState()
        val pausedChapterIds by screenModel.pausedChapterIds.collectAsState()
        val selection by screenModel.selection.collectAsState()
        val lazyListState = rememberLazyListState()
        val downloadCount by remember {
            derivedStateOf { groups.sumOf { it.downloads.size } }
        }
        val actions = remember(screenModel) { screenModel.toQueueActions() }

        BackHandler(enabled = selection.isNotEmpty(), onBack = screenModel::clearSelection)
        // KMK <--

        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
        var fabExpanded by remember { mutableStateOf(true) }
        val nestedScrollConnection = remember {
            // All this lines just for fab state :/
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    fabExpanded = available.y >= 0
                    return scrollBehavior.nestedScrollConnection.onPreScroll(available, source)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    return scrollBehavior.nestedScrollConnection.onPostScroll(consumed, available, source)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    return scrollBehavior.nestedScrollConnection.onPreFling(available)
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    return scrollBehavior.nestedScrollConnection.onPostFling(consumed, available)
                }
            }
        }

        Scaffold(
            topBar = topBar@{
                // KMK -->
                if (selection.isNotEmpty()) {
                    DownloadQueueSelectionAppBar(
                        selectedCount = selection.size,
                        screenModel = screenModel,
                        navigateUp = navigator::pop,
                    )
                    return@topBar
                }
                // KMK <--
                AppBar(
                    titleContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(MR.strings.label_download_queue),
                                maxLines = 1,
                                modifier = Modifier.weight(1f, false),
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (downloadCount > 0) {
                                val pillAlpha = if (isSystemInDarkTheme()) 0.12f else 0.08f
                                Pill(
                                    text = "$downloadCount",
                                    modifier = Modifier.padding(start = 4.dp),
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = pillAlpha),
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    },
                    navigateUp = navigator::pop,
                    actions = {
                        if (/* KMK --> */ groups /* KMK <-- */.isNotEmpty()) {
                            // KMK -->
                            var groupingExpanded by remember { mutableStateOf(false) }
                            DropdownMenu(
                                expanded = groupingExpanded,
                                onDismissRequest = { groupingExpanded = false },
                            ) {
                                DownloadQueueGrouping.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(text = stringResource(option.titleRes)) },
                                        onClick = {
                                            groupingExpanded = false
                                            screenModel.setGrouping(option)
                                        },
                                        trailingIcon = {
                                            if (option == grouping) {
                                                Icon(imageVector = Icons.Outlined.Check, contentDescription = null)
                                            }
                                        },
                                    )
                                }
                            }
                            // KMK <--
                            var sortExpanded by remember { mutableStateOf(false) }
                            val onDismissRequest = { sortExpanded = false }
                            DropdownMenu(
                                expanded = sortExpanded,
                                onDismissRequest = onDismissRequest,
                            ) {
                                NestedMenuItem(
                                    text = { Text(text = stringResource(MR.strings.action_order_by_upload_date)) },
                                    children = { closeMenu ->
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_newest)) },
                                            onClick = {
                                                // KMK -->
                                                screenModel.sortWithinGroups(
                                                    { it.chapter.dateUpload },
                                                    true,
                                                )
                                                // KMK <--
                                                closeMenu()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_oldest)) },
                                            onClick = {
                                                // KMK -->
                                                screenModel.sortWithinGroups(
                                                    { it.chapter.dateUpload },
                                                    false,
                                                )
                                                // KMK <--
                                                closeMenu()
                                            },
                                        )
                                    },
                                )
                                NestedMenuItem(
                                    text = { Text(text = stringResource(MR.strings.action_order_by_chapter_number)) },
                                    children = { closeMenu ->
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_asc)) },
                                            onClick = {
                                                // KMK -->
                                                screenModel.sortWithinGroups(
                                                    { it.chapter.chapterNumber },
                                                    false,
                                                )
                                                // KMK <--
                                                closeMenu()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_desc)) },
                                            onClick = {
                                                // KMK -->
                                                screenModel.sortWithinGroups(
                                                    { it.chapter.chapterNumber },
                                                    true,
                                                )
                                                // KMK <--
                                                closeMenu()
                                            },
                                        )
                                    },
                                )
                            }

                            AppBarActions(
                                persistentListOf(
                                    // KMK -->
                                    AppBar.Action(
                                        title = stringResource(KMR.strings.download_queue_group_by),
                                        icon = Icons.Outlined.Layers,
                                        onClick = { groupingExpanded = true },
                                    ),
                                    // KMK <--
                                    AppBar.Action(
                                        title = stringResource(MR.strings.action_sort),
                                        icon = Icons.AutoMirrored.Outlined.Sort,
                                        onClick = { sortExpanded = true },
                                    ),
                                    AppBar.OverflowAction(
                                        title = stringResource(MR.strings.action_cancel_all),
                                        onClick = { screenModel.clearQueue() },
                                    ),
                                ),
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            floatingActionButton = {
                val isRunning by screenModel.isDownloaderRunning.collectAsState()
                SmallExtendedFloatingActionButton(
                    text = {
                        val id = if (isRunning) {
                            MR.strings.action_pause
                        } else {
                            MR.strings.action_resume
                        }
                        Text(text = stringResource(id))
                    },
                    icon = {
                        val icon = if (isRunning) {
                            Icons.Outlined.Pause
                        } else {
                            Icons.Filled.PlayArrow
                        }
                        Icon(imageVector = icon, contentDescription = null)
                    },
                    onClick = {
                        if (isRunning) {
                            screenModel.pauseDownloads()
                        } else {
                            screenModel.startDownloads()
                        }
                    },
                    expanded = fabExpanded,
                    modifier = Modifier.animateFloatingActionButton(
                        visible = /* KMK --> */ groups /* KMK <-- */.isNotEmpty() &&
                            /* KMK --> */ selection.isEmpty() /* KMK <-- */,
                        alignment = Alignment.BottomEnd,
                    ),
                )
            },
        ) { contentPadding ->
            if (/* KMK --> */ groups /* KMK <-- */.isEmpty()) {
                EmptyScreen(
                    stringRes = MR.strings.information_no_downloads,
                    modifier = Modifier.padding(contentPadding),
                )
                return@Scaffold
            }

            // KMK -->
            Box(modifier = Modifier.nestedScroll(nestedScrollConnection)) {
                DownloadQueueContent(
                    groups = groups,
                    showHeaders = grouping != DownloadQueueGrouping.NONE,
                    pausedChapterIds = pausedChapterIds,
                    selection = selection,
                    lazyListState = lazyListState,
                    contentPadding = contentPadding,
                    actions = actions,
                )
            }
            // KMK <--
        }
    }
}

// KMK -->
@Composable
private fun DownloadQueueSelectionAppBar(
    selectedCount: Int,
    screenModel: DownloadQueueScreenModel,
    navigateUp: () -> Unit,
) {
    AppBar(
        title = stringResource(MR.strings.label_download_queue),
        navigateUp = navigateUp,
        actionModeCounter = selectedCount,
        onCancelActionMode = screenModel::clearSelection,
        actionModeActions = {
            AppBarActions(
                persistentListOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_all),
                        icon = Icons.Outlined.SelectAll,
                        onClick = screenModel::selectAll,
                    ),
                    AppBar.Action(
                        title = stringResource(MR.strings.action_pause),
                        icon = Icons.Outlined.Pause,
                        onClick = { screenModel.setSelectedPaused(true) },
                    ),
                    AppBar.Action(
                        title = stringResource(MR.strings.action_resume),
                        icon = Icons.Filled.PlayArrow,
                        onClick = { screenModel.setSelectedPaused(false) },
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_select_inverse),
                        onClick = screenModel::invertSelection,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_move_to_top),
                        onClick = { screenModel.moveSelected(toTop = true) },
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_move_to_bottom),
                        onClick = { screenModel.moveSelected(toTop = false) },
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_cancel),
                        onClick = screenModel::cancelSelected,
                    ),
                ),
            )
        },
    )
}

private val DownloadQueueGrouping.titleRes
    get() = when (this) {
        DownloadQueueGrouping.SERIES -> KMR.strings.download_queue_group_series
        DownloadQueueGrouping.SOURCE -> KMR.strings.download_queue_group_source
        DownloadQueueGrouping.NONE -> KMR.strings.download_queue_group_none
    }

private fun DownloadQueueScreenModel.toQueueActions() = object : DownloadQueueActions {
    override fun onReorder(groups: List<DownloadQueueGroup>) = reorderGroups(groups)
    override fun onMove(download: Download, move: QueueMove) = moveDownload(download, move)
    override fun onMoveGroup(group: DownloadQueueGroup, move: QueueMove) = moveGroup(group, move)
    override fun onTogglePause(download: Download) = togglePaused(download)
    override fun onToggleGroupPause(group: DownloadQueueGroup) = toggleGroupPaused(group)
    override fun onCancel(download: Download) = cancel(listOf(download))
    override fun onCancelGroup(group: DownloadQueueGroup) = cancel(group.downloads)
    override fun onShowManga(mangaId: Long) = showManga(mangaId)
    override fun onToggleSelection(download: Download) = toggleSelection(download)
    override fun onToggleGroupSelection(group: DownloadQueueGroup) = toggleGroupSelection(group)
}
// KMK <--
