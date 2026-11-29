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

    @Test
    fun revisions_getOwnNames() {
        val store = FileStore(temp.root)
        assertThat(store.stickerWebpFile("p1", "s1", "r1").path).endsWith("p1/s1_r1.webp")
        assertThat(store.stickerMaskFile("p1", "s1", "r1").path).endsWith("p1/mask_s1_r1.png")
        assertThat(store.trayFile("p1", "r1").path).endsWith("p1/tray_r1.png")
        assertThat(FileStore.isTrayFileName("tray_r1.png")).isTrue()
        assertThat(FileStore.isTrayFileName("s1.webp")).isFalse()
        assertThat(store.newRevision()).isNotEqualTo(store.newRevision())
    }

    @Test
    fun deleteSticker_removesTheDirectoryOnlyWhenEmpty() {
        val store = FileStore(temp.root)
        // A pack deleted mid-save: the save recreated the directory, then its cleanup runs.
        store.writeAtomically(store.stickerWebpFile("gone", "s1"), byteArrayOf(1))
        store.deleteSticker("gone", "s1")
        assertThat(store.packDir("gone").exists()).isFalse()

        store.writeAtomically(store.stickerWebpFile("kept", "s1"), byteArrayOf(1))
        store.writeAtomically(store.trayFile("kept"), byteArrayOf(1))
        store.deleteSticker("kept", "s1")
        assertThat(store.trayFile("kept").exists()).isTrue()
    }

    @Test
    fun deleteSticker_removesAllRevisions_butNotOtherStickers() {
        val store = FileStore(temp.root)
        val mine = listOf(
            store.stickerSourceFile("p1", "s1"),
            store.stickerWebpFile("p1", "s1"),
            store.stickerWebpFile("p1", "s1", "r1"),
            store.stickerMaskFile("p1", "s1", "r2"),
        )
        val others = listOf(store.stickerWebpFile("p1", "s10"), store.stickerWebpFile("p1", "s2", "r1"), store.trayFile("p1"))
        (mine + others).forEach { store.writeAtomically(it, byteArrayOf(1)) }

        store.deleteSticker("p1", "s1")

        mine.forEach { assertThat(it.exists()).isFalse() }
        others.forEach { assertThat(it.exists()).isTrue() }
    }

    @Test
    fun deleteInPack_ignoresFilesOutsideThePack() {
        val store = FileStore(temp.root)
        val outside = temp.newFile("keep.png")
        val inside = store.trayFile("p1", "r1").also { store.writeAtomically(it, byteArrayOf(1)) }
        store.deleteInPack("p1", outside.path)
        store.deleteInPack("p1", null)
        store.deleteInPack("p1", inside.path)
        assertThat(outside.exists()).isTrue()
        assertThat(inside.exists()).isFalse()
    }
}
