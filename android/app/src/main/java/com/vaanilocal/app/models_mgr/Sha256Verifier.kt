package com.vaanilocal.app.models_mgr

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object Sha256Verifier {

    fun computeSha256(file: File): String =
        file.inputStream().use { computeSha256(it) }

    fun computeSha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var read = input.read(buffer)
        while (read != -1) {
            digest.update(buffer, 0, read)
            read = input.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verify(file: File, expectedSha256: String): Boolean {
        if (!file.exists()) return false
        return computeSha256(file).equals(expectedSha256.trim(), ignoreCase = true)
    }
}
