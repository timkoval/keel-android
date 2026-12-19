package dev.keel.core

import dev.keel.wire.BoardRow
import dev.keel.wire.BoardSnap
import dev.keel.wire.FeedbackRow
import dev.keel.wire.JobRow
import dev.keel.wire.PermitMark
import dev.keel.wire.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun row(id: String, state: String, updated: String = "2026-12-18T00:00:00Z", jobs: List<JobRow> = emptyList(), question: Boolean = false, paneWait: String? = null) =
    BoardRow(
        id, "Title $id", state, updated, null, null, null, null, null, null, null, null,
        false, null, emptyList(), null, jobs, question, paneWait, null, null,
    )

private fun job(id: String, state: String = "queued", kind: String = "code", canAccept: Boolean = false, canFix: Boolean = false, canReturn: Boolean = false) =
    JobRow(id, "Job", state, kind, null, false, null, null, canAccept, canFix, canReturn, false)

class BoardReducerTest {
    @Test
    fun attentionRanksAndMarksMatchTheTui() {
        assertEquals(0, attentionRank(row("k1", "merge_conflict")))
        assertEquals(1, attentionRank(row("k2", "implementing", question = true)))
        assertEquals(1, attentionRank(row("k3", "implementing", paneWait = "pane")))
        assertEquals(2, attentionRank(row("k4", "awaiting_plan_review")))
        assertEquals(3, attentionRank(row("k5", "awaiting_approval")))
        assertEquals(4, attentionRank(row("k6", "implementing", jobs = listOf(job("j", canAccept = true)))))
        assertEquals(5, attentionRank(row("k7", "implementing")))
        assertEquals(6, attentionRank(row("k8", "done")))
        assertEquals(7, attentionRank(row("k9", "dropped")))
        assertEquals("!", attentionMark(row("k1", "merge_conflict")))
        assertEquals("*", attentionMark(row("k2", "implementing", question = true)))
        assertEquals(" ", attentionMark(row("k7", "implementing")))
    }

    @Test
    fun needsYouIncludesRevisionRequestsManualJobsAndPermits() {
        val snap = BoardSnap(
            items = listOf(
                row("rev", "revision_requested"),
                row("manual", "implementing", jobs = listOf(job("jm", "queued", "manual"))),
                row("work", "implementing"),
                row("permit-item", "implementing"),
            ),
            permits = listOf(
                PermitMark(TargetKind.Item, "permit-item", null, "permission", "allow?", emptyList()),
            ),
            planReview = emptyList(),
            feedback = emptyList(),
        )
        val ids = visibleRows(snap, BoardFilter.NeedsYou, "").map { it.id }
        assertTrue(ids.contains("rev"))
        assertTrue(ids.contains("manual"))
        assertTrue(ids.contains("permit-item"))
        assertFalse(ids.contains("work"))
    }

    @Test
    fun visibleRowsSortsByRankThenUpdatedDescending() {
        val snap = BoardSnap(
            items = listOf(
                row("low", "implementing", "2026-12-18T02:00:00Z"),
                row("newer", "merge_conflict", "2026-12-18T01:00:00Z"),
                row("older", "merge_conflict", "2026-12-18T00:00:00Z"),
            ),
            permits = emptyList(), planReview = emptyList(), feedback = emptyList(),
        )
        assertEquals(listOf("newer", "older", "low"), visibleRows(snap, BoardFilter.All, "").map { it.id })
    }

    @Test
    fun jobPermitRowsInsertAfterTheirParentAndSearchRunsLast() {
        val snap = BoardSnap(
            items = listOf(row("k1", "implementing"), row("k2", "implementing")),
            permits = listOf(
                PermitMark(TargetKind.Job, "j1", "k1", "permission", "run bash?", emptyList()),
                PermitMark(TargetKind.Job, "j2", "missing", "question", "pick one", listOf("a", "b")),
            ),
            planReview = emptyList(), feedback = emptyList(),
        )
        val all = visibleRows(snap, BoardFilter.All, "").map { it.id }
        assertEquals(listOf("k1", "j1", "k2", "j2"), all)
        assertEquals(listOf("j2"), visibleRows(snap, BoardFilter.All, "pick").map { it.id })
    }

    @Test
    fun feedbackFilterDedupesAwaitingApproval() {
        val snap = BoardSnap(
            items = listOf(
                row("k1", "implementing"),
                row("k2", "awaiting_approval"),
            ),
            permits = emptyList(),
            planReview = emptyList(),
            feedback = listOf(FeedbackRow("j1", "k1")),
        )
        val rows = visibleRows(snap, BoardFilter.Feedback, "")
        assertEquals(listOf("k1", "k2"), rows.map { it.id })
        assertEquals("j1", rows.first().focusJobId)
    }

    @Test
    fun cardEligibilityMirrorsUiGates() {
        val eligible = cardEligibility("awaiting_approval", "ops", true, 0, null, null, false, false)
        assertTrue(eligible.canApply)
        assertTrue(eligible.canReject)
        assertFalse(eligible.canApprove)
        val needs = cardEligibility("awaiting_approval", "ops", true, 1, null, null, false, false)
        assertFalse(needs.canApply)
        assertTrue(needs.canRetryNeeds)
        assertEquals(true, cardEligibility("merged", "code", false, 0, null, "https://pr", false, false).canResolvePr)
        assertEquals(true, cardEligibility("done", "ops", false, 0, null, null, false, false).canReopen)
        assertTrue("apply" in STRONG_ACTIONS && "drop" in STRONG_ACTIONS)
    }
}
