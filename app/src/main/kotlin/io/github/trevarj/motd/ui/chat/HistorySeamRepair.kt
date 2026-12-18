package io.github.trevarj.motd.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.paging.ItemSnapshotList
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.history.TimelineSeam
import io.github.trevarj.motd.ui.components.historySeamFinish

internal val LocalHistorySeamRepair = compositionLocalOf<HistorySeamRepair?> { null }

internal class LoadingSeam(
    val gapId: Long,
    val newer: TimelineAnchor,
    val older: TimelineAnchor,
) {
    var edgeWidth = 0
    var centerInset = 0

    fun occupiesSlot(seam: TimelineSeam): Boolean = seam.position > older && seam.position <= newer

    fun containsArrival(row: MessageEntity): Boolean = row.id != older.eventId && row.timelineAnchor() > older
}

internal class HistorySeamRepair(
    private val list: LazyListState,
) {
    private var previousSeams = emptyList<TimelineSeam>()
    private var loading: LoadingSeam? = null
    private var awaitingPage: LoadingSeam? = null
    private var closing by mutableStateOf<LoadingSeam?>(null)

    private fun visibleIndex(
        seam: LoadingSeam,
        inset: Int,
    ): Int? {
        val layout = list.layoutInfo
        val row = layout.visibleItemsInfo.firstOrNull { it.key == seam.newer.eventId } ?: return null
        val edge = row.offset + row.size - inset
        if (row.size <= inset || edge <= 0 || edge >= layout.viewportEndOffset - layout.afterContentPadding) return null
        return row.index
    }

    fun placed(
        seam: LoadingSeam,
        height: Int,
    ) {
        seam.centerInset = height / 2
        if (seam.edgeWidth > 0 && visibleIndex(seam, seam.centerInset) != null) {
            loading = seam
        } else if (loading?.gapId == seam.gapId) {
            loading = null
        }
    }

    private fun presentedNeighbor(
        seam: LoadingSeam,
        rows: ItemSnapshotList<MessageEntity>,
        inset: Int,
    ): MessageEntity? {
        val index = Snapshot.withoutReadObservation { visibleIndex(seam, inset) } ?: return null
        if (index + 1 >= rows.size || rows[index]?.id != seam.newer.eventId) return null
        return rows[index + 1]
    }

    fun placementBoundary(
        seams: List<TimelineSeam>,
        rows: ItemSnapshotList<MessageEntity>,
    ): TimelineAnchor? {
        val added = if (seams === previousSeams) null else seams.lastOrNull { it !in previousSeams }?.position
        val seam = loading ?: closing ?: awaitingPage ?: return added
        if (added != null && added >= seam.newer) return added
        val removing = previousSeams !== seams && previousSeams.any { it.gapId == seam.gapId } && seams.none { it.gapId == seam.gapId }
        val neighbor = presentedNeighbor(seam, rows, if (removing) seam.centerInset else 0) ?: return added
        return if (removing || seam.containsArrival(neighbor)) seam.newer else added
    }

    private fun resolved(
        seam: LoadingSeam,
        state: TimelineSeamState,
        rows: ItemSnapshotList<MessageEntity>,
    ): Boolean {
        if (seam.gapId in state.failed || state.seams.any { it.gapId == seam.gapId || seam.occupiesSlot(it) }) return false
        val index = Snapshot.withoutReadObservation { visibleIndex(seam, 0) } ?: return false
        return index + 1 < rows.size && rows[index]?.timelineAnchor() == seam.newer && rows[index + 1] != null
    }

    @Composable
    fun finish(
        state: TimelineSeamState,
        rows: ItemSnapshotList<MessageEntity>,
        enabled: Boolean,
    ): Pair<Long, Modifier>? {
        val pending = loading
        val candidate = pending?.takeUnless { it.gapId in state.filling } ?: closing
        val active = candidate?.takeIf { enabled && resolved(it, state, rows) }
        if (pending != null || awaitingPage != null || previousSeams !== state.seams || active !== closing) {
            SideEffect {
                awaitingPage =
                    (pending ?: awaitingPage)?.takeIf { seam ->
                        enabled && seam.gapId !in state.failed &&
                            state.seams.none { it.gapId == seam.gapId || seam.occupiesSlot(it) } &&
                            presentedNeighbor(seam, rows, seam.centerInset)?.id == seam.older.eventId
                    }
                if (pending != null) {
                    val gap = state.seams.firstOrNull { it.gapId == pending.gapId }
                    val moved = gap != null && (!gap.recoverable || gap !in previousSeams)
                    val ended = pending.gapId !in state.filling && (pending.gapId in state.failed || gap == null)
                    if (!enabled || moved || ended) loading = null
                }
                previousSeams = state.seams
                closing = active
            }
        }
        if (active == null) return null
        val elapsed = remember(active) { Animatable(0f) }
        LaunchedEffect(active) {
            elapsed.animateTo(1f, tween(183, easing = LinearEasing))
            closing = null
        }
        return active.newer.eventId to Modifier.historySeamFinish(active.edgeWidth) { elapsed.value }
    }
}
