package se.farmfield.weightline.data

import org.junit.Assert.*
import org.junit.Test

class BackfillPolicyTest {
    private fun days(permission: String, completed: Set<String>, history: Boolean = true,
                     background: Boolean = false, force: Boolean = false) =
        BackfillPolicy.days(permission, completed, history, background, force, 1095L, 45L)

    @Test
    fun failedCategoryRetriesFullHistoryWhileSuccessfulCategoriesStayQuick() {
        val state = BackfillPolicy.afterRefresh(emptySet(), setOf("weight", "nutrition"),
            setOf("weight"), true, false)
        assertEquals(45L, days("weight", state))
        assertEquals(1095L, days("nutrition", state))
    }

    @Test
    fun newPermissionAndExpandedHistoryHaveTheirOwnBackfill() {
        val state = setOf(BackfillPolicy.key("weight", false))
        assertEquals(29L, days("weight", state, history = false))
        assertEquals(1095L, days("weight", state))
        assertEquals(1095L, days("nutrition", state))
    }

    @Test
    fun backgroundRefreshCannotCompleteOrEraseForegroundBackfill() {
        val state = setOf(BackfillPolicy.key("weight", true))
        assertEquals(45L, days("nutrition", state, background = true))
        assertEquals(state, BackfillPolicy.afterRefresh(state, setOf("nutrition"),
            setOf("nutrition"), true, true))
    }

    @Test
    fun failedForcedReloadAndRevokedCategoriesRequireBackfillAgain() {
        val state = setOf(BackfillPolicy.key("weight", true), BackfillPolicy.key("nutrition", true))
        assertEquals(1095L, days("weight", state, force = true))
        val failed = BackfillPolicy.afterRefresh(state, setOf("weight"), emptySet(), true, false)
        assertTrue(failed.isEmpty())
        assertEquals(1095L, days("weight", failed))
    }

    @Test
    fun backgroundRefreshDoesNotClaimACompletedGap() {
        val previous = mapOf("weight" to 100L)
        assertEquals(previous,
            BackfillPolicy.updatedSuccessTimes(previous, setOf("weight"), 999L, background = true))
        assertEquals(mapOf("weight" to 999L, "nutrition" to 999L),
            BackfillPolicy.updatedSuccessTimes(previous, setOf("weight", "nutrition"), 999L, background = false))
    }

    @Test
    fun longGapExtendsTheNextRoutineReadToCoverIt() {
        val now = 1_800_000_000_000L
        assertEquals(61L, BackfillPolicy.coveredDays(45L, now - 60 * 86_400_000L, now, 1095L))
        assertEquals(1095L, BackfillPolicy.coveredDays(45L, now - 2_000 * 86_400_000L, now, 1095L))
        assertEquals(45L, BackfillPolicy.coveredDays(45L, 0L, now, 1095L))
    }

    @Test
    fun losingThenRegainingHistoryRequiresAnExpandedBackfill() {
        val history = setOf(BackfillPolicy.key("weight", true))
        val limited = BackfillPolicy.afterRefresh(history, setOf("weight"), setOf("weight"), false, false)
        assertEquals(1095L, days("weight", limited))
    }
}
