package com.ikanasinn.stikerin.feature.editor.mask

/**
 * Undo/redo of editor snapshots. Each entry is a full copy (a 512x512 mask is 256 KB), capped
 * at [limit] so memory stays bounded.
 */
class MaskHistory<T>(private val limit: Int = DEFAULT_LIMIT) {
    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** What the last [push] removed, so [discardLast] can put it back; null after any other call. */
    private var undoPush: PushUndo<T>? = null

    private class PushUndo<T>(val redo: List<T>, val dropped: T?)

    /** Records the state before a change. A new change clears the redo stack. */
    fun push(before: T) {
        undoStack.addLast(before)
        val dropped = if (undoStack.size > limit) undoStack.removeFirst() else null
        undoPush = PushUndo(redoStack.toList(), dropped)
        redoStack.clear()
    }

    /** Returns the state to go back to, remembering [current] for redo; null if nothing to undo. */
    fun undo(current: T): T? {
        undoPush = null
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        return previous
    }

    fun redo(current: T): T? {
        undoPush = null
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        return next
    }

    /**
     * Drops the last pushed state without redo (a cancelled change). Right after [push], this also
     * brings back the redo stack and any entry the push dropped, as if the push never happened.
     */
    fun discardLast(): T? {
        val last = undoStack.removeLastOrNull() ?: return null
        undoPush?.let { restore ->
            restore.dropped?.let { undoStack.addFirst(it) }
            redoStack.clear()
            redoStack.addAll(restore.redo)
        }
        undoPush = null
        return last
    }

    companion object {
        const val DEFAULT_LIMIT = 30
    }
}
