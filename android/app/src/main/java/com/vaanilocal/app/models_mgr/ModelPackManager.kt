package com.vaanilocal.app.models_mgr

import android.content.Context
import android.net.Uri
import com.vaanilocal.app.model.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Manages swappable voxmesh-<EN|HI>-<version>.zip model packs.
 * Supports Import Local Pack (for Members 2-5 offline handoff) and atomic extraction.
 */
class ModelPackManager(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    fun getActiveModelDir(role: Role): File? {
        val roleDir = File(context.filesDir, "models/${role.code}")
        if (!roleDir.exists()) return null
        return roleDir.listFiles()
            ?.filter { it.isDirectory && File(it, ".ready").exists() && File(it, "manifest.json").exists() }
            ?.maxByOrNull { it.lastModified() }
    }

    fun loadManifest(modelDir: File): ModelManifest? {
        val file = File(modelDir, "manifest.json")
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<ModelManifest>(file.readText()) }.getOrNull()
    }

    suspend fun importLocalPack(uri: Uri, expectedRole: Role): Result<ModelManifest> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tempDir = File(context.cacheDir, "model_import_${System.currentTimeMillis()}")
                tempDir.mkdirs()

                try {
                    context.contentResolver.openInputStream(uri)?.use { rawIn ->
                        ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                val outFile = File(tempDir, entry.name)
                                // Zip-slip protection
                                require(outFile.canonicalPath.startsWith(tempDir.canonicalPath)) {
                                    "Unsafe zip entry: ${entry.name}"
                                }
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    } ?: error("Cannot open selected zip URI")

                    val manifestFile = File(tempDir, "manifest.json")
                    require(manifestFile.exists()) { "manifest.json missing in zip pack" }
                    val manifest = json.decodeFromString<ModelManifest>(manifestFile.readText())
                    require(manifest.role.equals(expectedRole.code, ignoreCase = true)) {
                        "Pack role ${manifest.role} does not match selected role ${expectedRole.code}"
                    }

                    // Validate required files exist
                    require(File(tempDir, manifest.vad.modelPath).exists()) { "Missing VAD model" }
                    require(File(tempDir, manifest.asr.encoderPath).exists()) { "Missing ASR encoder" }
                    require(File(tempDir, manifest.asr.decoderPath).exists()) { "Missing ASR decoder" }
                    require(File(tempDir, manifest.asr.joinerPath).exists()) { "Missing ASR joiner" }
                    require(File(tempDir, manifest.asr.tokensPath).exists()) { "Missing ASR tokens" }
                    require(File(tempDir, manifest.nmt.modelDir).exists()) { "Missing NMT directory" }
                    require(File(tempDir, manifest.tts.modelPath).exists()) { "Missing TTS model" }

                    // Verify optional SHA-256 checksums if provided
                    manifest.vad.sha256?.let {
                        require(Sha256Verifier.verify(File(tempDir, manifest.vad.modelPath), it)) {
                            "VAD SHA-256 mismatch"
                        }
                    }

                    val targetDir = File(context.filesDir, "models/${expectedRole.code}/${manifest.version}")
                    if (targetDir.exists()) targetDir.deleteRecursively()
                    targetDir.parentFile?.mkdirs()
                    check(tempDir.renameTo(targetDir)) { "Failed to move extracted pack to filesDir" }
                    File(targetDir, ".ready").writeText("ok")
                    manifest
                } finally {
                    if (tempDir.exists()) tempDir.deleteRecursively()
                }
            }
        }
}
