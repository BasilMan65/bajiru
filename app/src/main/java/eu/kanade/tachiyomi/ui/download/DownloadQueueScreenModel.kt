package eu.kanade.tachiyomi.ui.download

import android.view.MenuItem
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.databinding.DownloadListBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.download.model.DownloadQueueGrouping
import tachiyomi.domain.download.service.DownloadPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DownloadQueueScreenModel(
    private val downloadManager: DownloadManager = Injekt.get(),
    // KMK -->
    private val navigator: Navigator? = null,
    // KMK <--
) : ScreenModel {

    private val _state = MutableStateFlow(emptyList<DownloadHeaderItem>())
    val state = _state.asStateFlow()

    // KMK -->
    private val downloadPreferences: DownloadPreferences = Injekt.get()
    private val groupingPreference = downloadPreferences.downloadQueueGrouping()

    val grouping: StateFlow<DownloadQueueGrouping> = groupingPreference.stateIn(screenModelScope)

    /**
     * The queue as the screen shows it. Reorders are applied to this order, so after any move the real queue
     * matches what the user sees.
     */
    val groups: StateFlow<ImmutableList<DownloadQueueGroup>> = combine(
        downloadManager.queueState,
        grouping,
    ) { downloads, currentGrouping -> downloads.toGroups(currentGrouping) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            screenModelScope,
            SharingStarted.Eagerly,
            downloadManager.queueState.value.toGroups(groupingPreference.get()),
        )

    val pausedChapterIds: StateFlow<Set<Long>> = downloadManager.pausedChapterIds

    private val _selection = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * Chapter ids of the selected rows.
     */
    val selection = _selection.asStateFlow()

    init {
        // Finished or cancelled downloads leave the selection too
        screenModelScope.launch {
            downloadManager.queueState.collect { downloads ->
                val queuedIds = downloads.mapTo(mutableSetOf()) { it.chapter.id }
                _selection.update { it intersect queuedIds }
            }
        }
    }

    fun setGrouping(grouping: DownloadQueueGrouping) {
        groupingPreference.set(grouping)
    }

    fun moveDownload(download: Download, move: QueueMove) {
        applyOrder(
            groups.value.flatMap { group ->
                val index = group.downloads.indexOf(download)
                if (index == -1) group.downloads else group.downloads.moved(index, move)
            },
        )
    }

    fun moveGroup(group: DownloadQueueGroup, move: QueueMove) {
        val current = groups.value
        val index = current.indexOfFirst { it.key == group.key }
        applyOrder(current.moved(index, move).flatMap { it.downloads })
    }

    /**
     * Moves the selected rows to the top or bottom. When grouped, their groups move with them.
     */
    fun moveSelected(toTop: Boolean) {
        val selected = selection.value
        applyOrder(displayedQueue().movedToEdge(toTop) { it.chapter.id in selected })
    }

    /**
     * Applies the result of a drag and drop, where rows only move inside their own group.
     */
    fun reorderGroups(groups: List<DownloadQueueGroup>) {
        applyOrder(groups.flatMap { it.downloads })
    }

    fun <R : Comparable<R>> sortWithinGroups(selector: (Download) -> R, reverse: Boolean) {
        applyOrder(
            groups.value.flatMap { group ->
                group.downloads.sortedBy(selector).let { if (reverse) it.reversed() else it }
            },
        )
    }

    fun togglePaused(download: Download) {
        val isPaused = download.chapter.id in pausedChapterIds.value
        downloadManager.setDownloadsPaused(listOf(download), paused = !isPaused)
    }

    /**
     * Pauses the whole group, or resumes it when every row in it is already paused.
     */
    fun toggleGroupPaused(group: DownloadQueueGroup) {
        val allPaused = group.downloads.all { it.chapter.id in pausedChapterIds.value }
        downloadManager.setDownloadsPaused(group.downloads, paused = !allPaused)
    }

    fun setSelectedPaused(paused: Boolean) {
        downloadManager.setDownloadsPaused(selectedDownloads(), paused)
        clearSelection()
    }

    fun cancelSelected() {
        cancel(selectedDownloads())
        clearSelection()
    }

    fun toggleSelection(download: Download) {
        val chapterId = download.chapter.id
        _selection.update { if (chapterId in it) it - chapterId else it + chapterId }
    }

    fun toggleGroupSelection(group: DownloadQueueGroup) {
        val chapterIds = group.downloads.mapTo(mutableSetOf()) { it.chapter.id }
        _selection.update { if (it.containsAll(chapterIds)) it - chapterIds else it + chapterIds }
    }

    fun selectAll() {
        _selection.value = displayedQueue().mapTo(mutableSetOf()) { it.chapter.id }
    }

    fun invertSelection() {
        val selected = selection.value
        _selection.value = displayedQueue()
            .filterNot { it.chapter.id in selected }
            .mapTo(mutableSetOf()) { it.chapter.id }
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    private fun displayedQueue(): List<Download> = groups.value.flatMap { it.downloads }

    private fun selectedDownloads(): List<Download> {
        val selected = selection.value
        return displayedQueue().filter { it.chapter.id in selected }
    }

    /**
     * Reordering restarts running downloads, so skip it when nothing changes.
     */
    private fun applyOrder(downloads: List<Download>) {
        if (downloads != downloadManager.queueState.value) {
            downloadManager.reorderQueue(downloads)
        }
    }

    private fun List<Download>.toGroups(grouping: DownloadQueueGrouping): ImmutableList<DownloadQueueGroup> {
        if (isEmpty()) return persistentListOf()
        return when (grouping) {
            DownloadQueueGrouping.SERIES -> groupInQueueOrder(this) { it.manga.id }.map { (mangaId, downloads) ->
                val first = downloads.first()
                DownloadQueueGroup(
                    key = "series-$mangaId",
                    title = first.manga.title,
                    subtitle = first.source.name,
                    mangaId = mangaId,
                    downloads = downloads.toImmutableList(),
                )
            }
            DownloadQueueGrouping.SOURCE -> groupInQueueOrder(this) { it.source.id }.map { (sourceId, downloads) ->
                DownloadQueueGroup(
                    key = "source-$sourceId",
                    title = downloads.first().source.name,
                    subtitle = null,
                    mangaId = null,
                    downloads = downloads.toImmutableList(),
                )
            }
            DownloadQueueGrouping.NONE -> listOf(
                DownloadQueueGroup(
                    key = "all",
                    title = "",
                    subtitle = null,
                    mangaId = null,
                    downloads = toImmutableList(),
                ),
            )
        }.toImmutableList()
    }
    // KMK <--

    lateinit var controllerBinding: DownloadListBinding

    /**
     * Adapter containing the active downloads.
     */
    var adapter: DownloadAdapter? = null

    /**
     * Map of jobs for active downloads.
     */
    private val progressJobs = mutableMapOf<Download, Job>()

    val listener = object : DownloadAdapter.DownloadItemListener {
        /**
         * Called when an item is released from a drag.
         *
         * @param position The position of the released item.
         */
        override fun onItemReleased(position: Int) {
            val adapter = adapter ?: return
            val downloads = adapter.headerItems.flatMap { header ->
                adapter.getSectionItems(header).map { item ->
                    (item as DownloadItem).download
                }
            }
            reorder(downloads)
        }

        /**
         * Called when the menu item of a download is pressed
         *
         * @param position The position of the item
         * @param menuItem The menu Item pressed
         */
        override fun onMenuItemClick(position: Int, menuItem: MenuItem) {
            val item = adapter?.getItem(position) ?: return
            if (item is DownloadItem) {
                when (menuItem.itemId) {
                    R.id.move_to_top, R.id.move_to_bottom -> {
                        val headerItems = adapter?.headerItems ?: return
                        val newDownloads = mutableListOf<Download>()
                        headerItems.forEach { headerItem ->
                            headerItem as DownloadHeaderItem
                            if (headerItem == item.header) {
                                headerItem.removeSubItem(item)
                                if (menuItem.itemId == R.id.move_to_top) {
                                    headerItem.addSubItem(0, item)
                                } else {
                                    headerItem.addSubItem(item)
                                }
                            }
                            newDownloads.addAll(headerItem.subItems.map { it.download })
                        }
                        reorder(newDownloads)
                    }
                    R.id.move_to_top_series, R.id.move_to_bottom_series -> {
                        val (selectedSeries, otherSeries) = adapter?.currentItems
                            ?.filterIsInstance<DownloadItem>()
                            ?.map(DownloadItem::download)
                            ?.partition { item.download.manga.id == it.manga.id }
                            ?: Pair(emptyList(), emptyList())
                        if (menuItem.itemId == R.id.move_to_top_series) {
                            reorder(selectedSeries + otherSeries)
                        } else {
                            reorder(otherSeries + selectedSeries)
                        }
                    }
                    R.id.cancel_download -> {
                        cancel(listOf(item.download))
                    }
                    R.id.cancel_series -> {
                        val allDownloadsForSeries = adapter?.currentItems
                            ?.filterIsInstance<DownloadItem>()
                            ?.filter { item.download.manga.id == it.download.manga.id }
                            ?.map(DownloadItem::download)
                        if (!allDownloadsForSeries.isNullOrEmpty()) {
                            cancel(allDownloadsForSeries)
                        }
                    }
                    // KMK -->
                    R.id.show_manga -> {
                        val mangaId = item.download.manga.id
                        showManga(mangaId = mangaId)
                    }
                    // KMK <--
                }
            }
        }
    }

    init {
        screenModelScope.launch {
            downloadManager.queueState
                .map { downloads ->
                    downloads
                        .groupBy { it.source }
                        .map { entry ->
                            DownloadHeaderItem(entry.key.id, entry.key.name, entry.value.size).apply {
                                addSubItems(0, entry.value.map { DownloadItem(it, this) })
                            }
                        }
                }
                .collect { newList -> _state.update { newList } }
        }
    }

    override fun onDispose() {
        for (job in progressJobs.values) {
            job.cancel()
        }
        progressJobs.clear()
        adapter = null
    }

    val isDownloaderRunning = downloadManager.isDownloaderRunning
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun getDownloadStatusFlow() = downloadManager.statusFlow()
    fun getDownloadProgressFlow() = downloadManager.progressFlow()

    fun startDownloads() {
        downloadManager.startDownloads()
    }

    fun pauseDownloads() {
        downloadManager.pauseDownloads()
    }

    fun clearQueue() {
        downloadManager.clearQueue()
    }

    fun reorder(downloads: List<Download>) {
        downloadManager.reorderQueue(downloads)
    }

    fun cancel(downloads: List<Download>) {
        downloadManager.cancelQueuedDownloads(downloads)
    }

    // KMK -->
    fun showManga(mangaId: Long) {
        navigator?.push(MangaScreen(mangaId))
    }
    // KMK <--

    fun <R : Comparable<R>> reorderQueue(selector: (DownloadItem) -> R, reverse: Boolean = false) {
        val adapter = adapter ?: return
        val newDownloads = mutableListOf<Download>()
        adapter.headerItems.forEach { headerItem ->
            headerItem as DownloadHeaderItem
            headerItem.subItems = headerItem.subItems.sortedBy(selector).toMutableList().apply {
                if (reverse) {
                    reverse()
                }
            }
            newDownloads.addAll(headerItem.subItems.map { it.download })
        }
        reorder(newDownloads)
    }

    /**
     * Called when the status of a download changes.
     *
     * @param download the download whose status has changed.
     */
    fun onStatusChange(download: Download) {
        when (download.status) {
            Download.State.DOWNLOADING -> {
                launchProgressJob(download)
                // Initial update of the downloaded pages
                onUpdateDownloadedPages(download)
            }
            Download.State.DOWNLOADED -> {
                cancelProgressJob(download)
                onUpdateProgress(download)
                onUpdateDownloadedPages(download)
            }
            Download.State.ERROR -> cancelProgressJob(download)
            else -> {
                /* unused */
            }
        }
    }

    /**
     * Observe the progress of a download and notify the view.
     *
     * @param download the download to observe its progress.
     */
    private fun launchProgressJob(download: Download) {
        val job = screenModelScope.launch {
            while (download.pages == null) {
                delay(50)
            }

            val progressFlows = download.pages!!.map(Page::progressFlow)
            combine(progressFlows, Array<Int>::sum)
                .distinctUntilChanged()
                .debounce(50)
                .collectLatest {
                    onUpdateProgress(download)
                }
        }

        // Avoid leaking jobs
        progressJobs.remove(download)?.cancel()

        progressJobs[download] = job
    }

    /**
     * Unsubscribes the given download from the progress subscriptions.
     *
     * @param download the download to unsubscribe.
     */
    private fun cancelProgressJob(download: Download) {
        progressJobs.remove(download)?.cancel()
    }

    /**
     * Called when the progress of a download changes.
     *
     * @param download the download whose progress has changed.
     */
    private fun onUpdateProgress(download: Download) {
        getHolder(download)?.notifyProgress()
    }

    /**
     * Called when a page of a download is downloaded.
     *
     * @param download the download whose page has been downloaded.
     */
    fun onUpdateDownloadedPages(download: Download) {
        getHolder(download)?.notifyDownloadedPages()
    }

    /**
     * Returns the holder for the given download.
     *
     * @param download the download to find.
     * @return the holder of the download or null if it's not bound.
     */
    private fun getHolder(download: Download): DownloadHolder? {
        return controllerBinding.root.findViewHolderForItemId(download.chapter.id) as? DownloadHolder
    }
}
