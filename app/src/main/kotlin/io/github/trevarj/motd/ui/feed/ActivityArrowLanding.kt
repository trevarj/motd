package io.github.trevarj.motd.ui.feed

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import io.github.trevarj.motd.data.db.SearchHit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class ActivityArrowLanding(
    private val list: LazyListState,
    private val rows: LazyPagingItems<SearchHit>,
    private val scope: CoroutineScope,
) {
    private class Mark(
        val key: Any,
        val offset: Int,
        val size: Int,
    )

    private var scroll: Job? = null
    private var target = 0
    private var interaction = 0L
    private var landed by mutableStateOf<Mark?>(null)

    fun dismiss() {
        interaction++
        landed = null
    }

    fun step(direction: Int) {
        dismiss()
        val snapshot = rows.itemSnapshotList
        if (snapshot.isEmpty()) return
        val from = if (scroll?.isActive == true) target else list.firstVisibleItemIndex
        val index = (from + direction).coerceIn(snapshot.indices)
        val key = snapshot[index]?.feedItemKey
        val tap = interaction
        target = index
        scroll?.cancel()
        scroll =
            scope.launch {
                list.animateScrollToItem(index)
                if (tap == interaction && key != null && rows.itemSnapshotList.getOrNull(index)?.feedItemKey == key) {
                    val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index && it.key == key && it.size > 0 }
                    if (item != null) landed = Mark(key, item.offset, item.size)
                }
            }
    }

    fun newest() {
        dismiss()
        scroll?.cancel()
        scope.launch { list.scrollToItem(0) }
    }

    fun interactions(): Modifier =
        Modifier
            .onPreviewKeyEvent {
                dismiss()
                false
            }.pointerInput(this) {
                awaitPointerEventScope {
                    while (true) {
                        val type = awaitPointerEvent(PointerEventPass.Initial).type
                        if (type == PointerEventType.Press || type == PointerEventType.Scroll) dismiss()
                    }
                }
            }

    private fun stillAt(item: Mark): Boolean =
        !list.isScrollInProgress &&
            list.layoutInfo.visibleItemsInfo.any {
                it.key == item.key && it.size == item.size && it.offset == item.offset && rows.itemSnapshotList.getOrNull(it.index)?.feedItemKey == item.key
            }

    @Composable
    fun tick(): Modifier {
        val item = landed ?: return Modifier
        val scale = scope.coroutineContext[MotionDurationScale]
        val growth = remember(item) { Animatable(if (scale?.scaleFactor == 0f) 1f else 0f) }
        LaunchedEffect(item) {
            if (growth.value < 1f) growth.animateTo(1f, tween(100))
        }
        LaunchedEffect(item) {
            snapshotFlow { stillAt(item) }.first { !it }
            if (landed === item) landed = null
        }
        val accent = MaterialTheme.colorScheme.primary
        return Modifier.drawWithContent {
            drawContent()
            if (!stillAt(item)) return@drawWithContent
            val width = 2.dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Ltr) width else size.width - 2 * width
            val center = item.offset + item.size / 2f
            val half = minOf(12.dp.toPx(), item.size.toFloat()) * growth.value / 2f
            val top = maxOf(0f, center - half)
            val bottom = minOf(size.height, center + half)
            if (bottom > top) drawRect(accent, Offset(x, top), Size(width, bottom - top))
        }
    }
}
