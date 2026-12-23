package com.playlists.app.ui.reorder

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.toOffset

class GridReorderDragState {
    var draggingKey by mutableStateOf<String?>(null)
        private set
    val isDragging get() = draggingKey != null
    private var visualPosition by mutableStateOf(Offset.Zero)
    private var orderDirty = false

    fun currentDragOffset(state: LazyGridState): Offset {
        val key = draggingKey ?: return Offset.Zero
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return Offset.Zero
        return visualPosition - item.offset.toOffset()
    }

    fun onDragStart(key: String, state: LazyGridState) {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        draggingKey = key
        visualPosition = item.offset.toOffset()
        orderDirty = false
    }

    fun onDrag(delta: Offset, state: LazyGridState, keys: MutableList<String>) {
        val key = draggingKey ?: return
        visualPosition += delta
        val items = state.layoutInfo.visibleItemsInfo
        val dragged = items.firstOrNull { it.key == key } ?: return
        val center = visualPosition + Offset(dragged.size.width / 2f, dragged.size.height / 2f)
        val target = items.firstOrNull {
            val local = center - it.offset.toOffset()
            local.x >= 0 && local.x < it.size.width && local.y >= 0 && local.y < it.size.height
        } ?: return
        val from = keys.indexOf(key)
        val to = keys.indexOf(target.key as? String ?: return)
        if (from < 0 || to < 0 || from == to) return
        keys.add(to, keys.removeAt(from))
        orderDirty = true
    }

    fun finishDrag(persist: () -> Unit) {
        if (orderDirty) persist()
        cancelDrag()
    }

    fun cancelDrag() {
        draggingKey = null
        orderDirty = false
    }
}
