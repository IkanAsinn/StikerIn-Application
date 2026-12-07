package com.ikanasinn.stikerin.core.sync.auth

import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

/** Keeps AppAuth's serialized AuthState in one encrypted file. */
class AuthStateStore(private val file: File, private val cipher: TokenCipher) {
    fun read(): String? {
        if (!file.isFile) return null
        return try {
            cipher.decrypt(file.readBytes()).toString(Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            // The key is gone (e.g. restored to another phone): the user signs in again.
            file.delete()
            null
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            file.delete()
            null
        }
    }

    fun write(json: String?) {
        if (json == null) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(cipher.encrypt(json.toByteArray(Charsets.UTF_8)))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Cannot write ${file.name}" }
        }
    }
}
