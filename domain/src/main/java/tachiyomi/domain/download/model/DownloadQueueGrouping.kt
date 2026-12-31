package tachiyomi.domain.download.model

/**
 * How the download queue screen groups its rows.
 */
enum class DownloadQueueGrouping {
    /** One group per series, so a whole series can be paused or moved at once. */
    SERIES,

    /** One group per source, like upstream Mihon. */
    SOURCE,

    /** A single flat list in true download priority order. */
    NONE,
}
