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

    /** Records the state before a change. A new change clears the redo stack. */
    fun push(before: T) {
        undoStack.addLast(before)
        if (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear()
    }

    /** Returns the state to go back to, remembering [current] for redo; null if nothing to undo. */
    fun undo(current: T): T? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        return previous
    }

    fun redo(current: T): T? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        return next
    }

    /** Drops the last pushed state without redo (a cancelled change). */
    fun discardLast(): T? = undoStack.removeLastOrNull()

    companion object {
        const val DEFAULT_LIMIT = 30
    }
}
