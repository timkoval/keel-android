package dev.keel.core

import dev.keel.wire.BoardRow
import dev.keel.wire.BoardSnap
import dev.keel.wire.JobRow
import dev.keel.wire.PermitMark
import dev.keel.wire.TargetKind

enum class BoardFilter(val label: String) {
    All("all"), NeedsYou("needs you"), PlanReview("plan review"), Feedback("feedback");
}

fun stateLabel(state: String): String = state.replace('_', ' ')

fun stopName(state: String): String? = when (state) {
    "inbox" -> "inbox"
    "planning", "awaiting_plan_review", "revision_requested", "revising" -> "plan"
    "awaiting_implementation", "implementing" -> "build"
    "awaiting_merge", "merge_conflict", "merged", "preparing", "awaiting_approval", "applying" -> "merge"
    "done" -> "done"
    else -> null
}

fun attentionRank(row: BoardRow): Int {
    if (row.state == "merge_conflict") return 0
    if (row.hasQuestion || row.paneWait != null) return 1
    if (row.state == "awaiting_plan_review") return 2
    if (row.state == "awaiting_approval") return 3
    if (row.jobs.any { it.canAccept }) return 4
    if (row.state == "merged" || row.state == "done") return 6
    if (row.state == "dropped") return 7
    return 5
}

fun attentionMark(row: BoardRow): String = when (attentionRank(row)) {
    0 -> "!"
    in 1..4 -> "*"
    else -> " "
}

fun needsYou(row: BoardRow, permitIds: Set<String>): Boolean =
    attentionRank(row) <= 4 ||
        row.state == "revision_requested" ||
        permitIds.contains(row.id) ||
        row.jobs.any {
            it.canAccept || it.canFix || it.canReturn ||
                it.state == "feedback_pending" || it.state == "awaiting_accept" ||
                (it.kind == "manual" && it.state == "queued")
        }

data class VisibleRow(
    val id: String,
    val title: String,
    val state: String,
    val updatedAt: String,
    val mark: String,
    val detail: String,
    val project: String?,
    val row: BoardRow?,
    val job: JobRow?,
    val permit: PermitMark?,
    val itemId: String?,
    val focusJobId: String?,
    val isPermit: Boolean = false,
)

private fun row(
    id: String, title: String, state: String, updatedAt: String, mark: String, detail: String,
    project: String?, row: BoardRow? = null, job: JobRow? = null, permit: PermitMark? = null,
    itemId: String? = null, focusJobId: String? = null, isPermit: Boolean = false,
) = VisibleRow(id, title, state, updatedAt, mark, detail, project, row, job, permit, itemId, focusJobId, isPermit)

private fun fromRow(row: BoardRow) = row(
    row.id, row.title, row.state, row.updatedAt, attentionMark(row),
    row.latest ?: row.note ?: row.reason ?: "", row.project, row = row, itemId = row.id,
)

private fun compareRows(a: BoardRow, b: BoardRow): Int {
    val rank = attentionRank(a).compareTo(attentionRank(b))
    if (rank != 0) return rank
    return b.updatedAt.compareTo(a.updatedAt)
}

fun visibleRows(snap: BoardSnap, filter: BoardFilter, query: String): List<VisibleRow> {
    val permitIds = snap.permits.filter { it.kind == TargetKind.Item }.map { it.id }.toSet()
    val base: List<VisibleRow> = when (filter) {
        BoardFilter.All -> snap.items.sortedWith(::compareRows).map { fromRow(it) }
        BoardFilter.NeedsYou -> snap.items.filter { needsYou(it, permitIds) || it.id in permitIds }
            .sortedWith(::compareRows).map { fromRow(it) }
        BoardFilter.PlanReview -> snap.planReview.mapNotNull { id ->
            snap.items.firstOrNull { it.id == id }?.let { fromRow(it) }
        }
        BoardFilter.Feedback -> {
            val out = mutableListOf<VisibleRow>()
            for (fb in snap.feedback) {
                val item = snap.items.firstOrNull { it.id == fb.itemId } ?: continue
                val job = item.jobs.firstOrNull { it.id == fb.jobId }
                out += row(
                    item.id, item.title, job?.state ?: item.state, item.updatedAt, "*",
                    "review ${fb.jobId}", item.project, row = item, job = job,
                    itemId = item.id, focusJobId = fb.jobId,
                )
            }
            for (item in snap.items) {
                if (item.state == "awaiting_approval" && out.none { it.id == item.id }) out += fromRow(item)
            }
            out
        }
    }
    val rows = base.toMutableList()
    for (p in snap.permits) {
        if (p.kind == TargetKind.Item) {
            val idx = rows.indexOfFirst { it.id == p.id }
            if (idx >= 0) rows[idx] = rows[idx].copy(
                mark = if (rows[idx].mark == " ") "*" else rows[idx].mark,
                detail = p.text,
                permit = p,
            )
            continue
        }
        val child = row(
            p.id, p.text.lineSequence().firstOrNull()?.take(80) ?: p.text, p.permitKind, "", "*",
            p.text, null, permit = p, itemId = p.itemId, isPermit = true,
        )
        val parent = p.itemId
        val parentIdx = if (parent == null) -1 else rows.indexOfFirst { it.row != null && it.id == parent }
        if (parentIdx >= 0) {
            var at = parentIdx + 1
            while (at < rows.size && rows[at].isPermit && rows[at].itemId == parent) at += 1
            rows.add(at, child)
        } else {
            rows.add(child)
        }
    }
    val needle = query.trim().lowercase()
    return if (needle.isEmpty()) rows else rows.filter { it.title.lowercase().contains(needle) }
}

data class CardEligibility(
    val canApprove: Boolean,
    val canApply: Boolean,
    val canReject: Boolean,
    val canMerge: Boolean,
    val canResolvePr: Boolean,
    val canRetryNeeds: Boolean,
    val canDrop: Boolean,
    val canReopen: Boolean,
    val canRepo: Boolean,
    val canNote: Boolean,
)

fun cardEligibility(
    state: String, kind: String, opsReady: Boolean, needsCount: Int, dropWord: String?,
    prUrl: String?, repoOpen: Boolean, commentOpen: Boolean,
): CardEligibility = CardEligibility(
    canApprove = state == "awaiting_plan_review",
    canApply = state == "awaiting_approval" && opsReady && needsCount == 0,
    canReject = state == "awaiting_approval",
    canMerge = state == "awaiting_merge",
    canResolvePr = state == "merged" && !prUrl.isNullOrBlank(),
    canRetryNeeds = state == "awaiting_approval" && needsCount > 0,
    canDrop = dropWord != null,
    canReopen = state == "done" && kind == "ops",
    canRepo = repoOpen,
    canNote = commentOpen,
)

val STRONG_ACTIONS = setOf("apply", "merge", "resolve_pr", "drop", "send", "discard", "calendar_delete")
