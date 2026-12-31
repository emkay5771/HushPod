package app.hushpod.background

/** Filtering may have waited for the charger since last night. After this long, nothing starts talking by itself. */
internal const val PLAYS_ON_WITHIN_MS = 5 * 60_000L

/**
 * Whether playback goes on by itself once the words it stopped for are ready. A podcast the listener pressed play on
 * always starts, however long it took to get ready. One that stopped partway, and any book, only goes on soon after.
 */
internal fun playsOnAfterWaiting(waitedMs: Long, isFolderFile: Boolean, wasPlaying: Boolean): Boolean =
    waitedMs < PLAYS_ON_WITHIN_MS || (!isFolderFile && !wasPlaying)
