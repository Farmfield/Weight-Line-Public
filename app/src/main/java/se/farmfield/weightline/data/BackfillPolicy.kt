package se.farmfield.weightline.data

/** Completion belongs to one permission and one history-access tier. */
internal object BackfillPolicy {
    fun key(permission: String, hasHistory: Boolean): String =
        "$permission:${if (hasHistory) "history" else "recent"}"

    fun days(
        permission: String, completed: Set<String>, hasHistory: Boolean,
        background: Boolean, force: Boolean, fullDays: Long, quickDays: Long,
    ): Long = when {
        !hasHistory -> 29L
        background -> quickDays
        force || key(permission, hasHistory) !in completed -> fullDays
        else -> quickDays
    }

    /** A long absence extends the next routine read to cover the gap, capped by the full limit. */
    fun coveredDays(baseDays: Long, lastSuccessMs: Long, nowMs: Long, fullDays: Long): Long {
        if (lastSuccessMs <= 0L) return baseDays
        val gapDays = ((nowMs - lastSuccessMs).coerceAtLeast(0L) / 86_400_000L) + 1L
        return minOf(fullDays, maxOf(baseDays, gapDays))
    }

    /**
     * Background reads only cover the short window, so they must not claim the gap was covered;
     * doing so would shrink the next foreground read and leave older records permanently missing.
     */
    fun updatedSuccessTimes(
        previous: Map<String, Long>,
        succeeded: Set<String>,
        nowMs: Long,
        background: Boolean,
    ): Map<String, Long> {
        if (background || succeeded.isEmpty()) return previous
        val updated = previous.toMutableMap()
        succeeded.forEach { updated[it] = nowMs }
        return updated
    }

    fun afterRefresh(
        completed: Set<String>, granted: Set<String>, succeeded: Set<String>,
        hasHistory: Boolean, background: Boolean,
    ): Set<String> {
        if (background) return completed
        // A failed full reload must remain eligible for a full retry. Remove revoked
        // categories too, so granting them again catches changes made in the meantime.
        val retained = completed.filterTo(mutableSetOf()) { key ->
            granted.any { key == key(it, hasHistory) }
        }
        for (permission in granted) {
            val key = key(permission, hasHistory)
            if (permission in succeeded) retained += key else retained -= key
        }
        return retained
    }
}
