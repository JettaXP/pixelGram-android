package com.pixelgram.android.feature.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

internal fun UiMessage.viewedIds(): List<Long> =
    parts.ifEmpty { listOf(this) }.filter { it.id > 0 && !it.pending && !it.failed }.map { it.id }

internal suspend fun LazyListState.positionAtUnread(messageId: Long, index: Int) {
    val layout = snapshotFlow { layoutInfo }.first { it.totalItemsCount > index }
    val item = layout.visibleItemsInfo.firstOrNull { it.key == messageId }
    if (item != null && item.offset >= layout.viewportStartOffset &&
        item.offset + item.size <= layout.viewportEndOffset) return
    if (!isScrollInProgress) scrollToItem(index)
}
