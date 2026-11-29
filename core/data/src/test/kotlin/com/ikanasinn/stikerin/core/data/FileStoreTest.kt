package com.ikanasinn.stikerin.core.data

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.file.FileStore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun layout_followsPackDirectory() {
        val store = FileStore(temp.root)
        assertThat(store.stickerWebpFile("p1", "s1").path).endsWith("p1/s1.webp")
        assertThat(store.stickerSourceFile("p1", "s1").path).endsWith("p1/src_s1.png")
        assertThat(store.trayFile("p1").path).endsWith("p1/tray.png")
    }

    @Test
    fun writeAtomically_replacesContent() {
        val store = FileStore(temp.root)
        val file = store.trayFile("p1")
        store.writeAtomically(file, byteArrayOf(1, 2))
        store.writeAtomically(file, byteArrayOf(3))
        assertThat(file.readBytes()).isEqualTo(byteArrayOf(3))
    }

    @Test(expected = IllegalArgumentException::class)
    fun pathTraversal_isRejected() {
        FileStore(temp.root).packDir("../etc")
    }
}
