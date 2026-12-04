package app.tremolo.shared.stats

/**
 * Works out when the wearer was doing a guided session, from the times of its recordings.
 * During a session the arm does scripted tasks, some chosen to bring tremor out, so a hidden
 * check that happens to fall inside one does not show everyday life and is left out of trials.
 */
object GuidedSessions {
    /** Labels of guided recordings start with this, which keeps them apart from the free ones. */
    const val LABEL_PREFIX = "Guided: "

    /** Recordings further apart than this belong to different sessions. */
    const val MAX_GAP_MILLIS = 10 * 60_000L

    /** Time before the first and after the last recording that still counts as the session. */
    const val MARGIN_MILLIS = 2 * 60_000L

    /** The stretches of time covered by sessions, given when each guided recording started. */
    fun spans(recordingTimes: List<Long>): List<LongRange> {
        val spans = ArrayList<LongRange>()
        var first = 0L
        var last = Long.MIN_VALUE
        for (time in recordingTimes.sorted()) {
            if (last != Long.MIN_VALUE && time - last > MAX_GAP_MILLIS) {
                spans += (first - MARGIN_MILLIS)..(last + MARGIN_MILLIS)
                last = Long.MIN_VALUE
            }
            if (last == Long.MIN_VALUE) first = time
            last = time
        }
        if (last != Long.MIN_VALUE) spans += (first - MARGIN_MILLIS)..(last + MARGIN_MILLIS)
        return spans
    }

    fun during(timeMillis: Long, spans: List<LongRange>): Boolean = spans.any { timeMillis in it }
}
