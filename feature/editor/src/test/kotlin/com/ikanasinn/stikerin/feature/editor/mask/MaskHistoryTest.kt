package com.ikanasinn.stikerin.feature.editor.mask

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MaskHistoryTest {
    @Test
    fun undoThenRedo_walksBackAndForth() {
        val history = MaskHistory<String>()
        history.push("a") // a -> b
        history.push("b") // b -> c
        assertThat(history.undo("c")).isEqualTo("b")
        assertThat(history.undo("b")).isEqualTo("a")
        assertThat(history.canUndo).isFalse()
        assertThat(history.undo("a")).isNull()
        assertThat(history.redo("a")).isEqualTo("b")
        assertThat(history.redo("b")).isEqualTo("c")
        assertThat(history.canRedo).isFalse()
    }

    @Test
    fun newChange_clearsRedo() {
        val history = MaskHistory<String>()
        history.push("a")
        history.undo("b")
        assertThat(history.canRedo).isTrue()
        history.push("a")
        assertThat(history.canRedo).isFalse()
    }

    @Test
    fun limit_dropsOldestEntries() {
        val history = MaskHistory<Int>(limit = 3)
        (1..5).forEach(history::push)
        assertThat(history.undo(6)).isEqualTo(5)
        assertThat(history.undo(5)).isEqualTo(4)
        assertThat(history.undo(4)).isEqualTo(3)
        assertThat(history.undo(3)).isNull()
    }

    @Test
    fun discardLast_removesWithoutRedo() {
        val history = MaskHistory<String>()
        history.push("a")
        assertThat(history.discardLast()).isEqualTo("a")
        assertThat(history.canUndo).isFalse()
        assertThat(history.canRedo).isFalse()
    }

    @Test
    fun discardLast_rightAfterPush_restoresRedo() {
        val history = MaskHistory<String>()
        history.push("a")
        history.undo("b") // redo holds "b"
        history.push("a") // a stroke starts: redo cleared
        assertThat(history.canRedo).isFalse()

        assertThat(history.discardLast()).isEqualTo("a") // the stroke became a pinch

        assertThat(history.canUndo).isFalse()
        assertThat(history.redo("a")).isEqualTo("b")
    }

    @Test
    fun discardLast_rightAfterPush_restoresDroppedOldest() {
        val history = MaskHistory<Int>(limit = 2)
        history.push(1)
        history.push(2)
        history.push(3) // drops 1
        history.discardLast()
        assertThat(history.undo(9)).isEqualTo(2)
        assertThat(history.undo(2)).isEqualTo(1)
    }
}
