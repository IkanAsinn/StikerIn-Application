package com.ikanasinn.stikerin.core.sync

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.sync.auth.AuthStateStore
import com.ikanasinn.stikerin.core.sync.auth.TokenCipher
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.crypto.AEADBadTagException

class AuthStateStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** Reversible, and fails like a lost Keystore key when [broken]. */
    private class FakeCipher(var broken: Boolean = false) : TokenCipher {
        override fun encrypt(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        override fun decrypt(encrypted: ByteArray): ByteArray {
            if (broken) throw AEADBadTagException()
            return encrypt(encrypted)
        }
    }

    @Test
    fun writesEncrypted_andReadsBack() {
        val file = File(temp.root, "backup/auth.bin")
        val store = AuthStateStore(file, FakeCipher())

        store.write("""{"refreshToken":"secret"}""")

        assertThat(file.readText()).doesNotContain("secret")
        assertThat(store.read()).isEqualTo("""{"refreshToken":"secret"}""")
    }

    @Test
    fun undecryptableState_isDroppedSoTheUserSignsInAgain() {
        val file = File(temp.root, "auth.bin")
        val cipher = FakeCipher()
        AuthStateStore(file, cipher).write("state")
        cipher.broken = true

        assertThat(AuthStateStore(file, cipher).read()).isNull()
        assertThat(file.exists()).isFalse()
    }

    @Test
    fun writeNull_deletesTheFile() {
        val file = File(temp.root, "auth.bin")
        val store = AuthStateStore(file, FakeCipher())
        store.write("state")

        store.write(null)

        assertThat(file.exists()).isFalse()
        assertThat(store.read()).isNull()
    }
}
