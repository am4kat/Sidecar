package com.example.sidecar.fixtures

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.sidecar.core.ArtifactReadResult
import com.example.sidecar.core.ArtifactReader
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes

data class ScenarioPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val defaultAsOfUtc: String,
    val defaultCheckFiles: Boolean,
)

enum class EvidenceInputMode(val label: String) {
    PRESET("Debug Presets"),
    EXTERNAL("Local / SAF"),
}

data class ExternalEvidenceSelection(
    val planRef: String = "",
    val receiptsRef: String = "",
    val artifactsDirRef: String = "",
    val stageRefs: Map<String, String> = emptyMap(),
)

/**
 * Read-only evidence source abstraction separating core Sidecar validation
 * from Android SAF / canonical local filesystem IO and debug-only fixtures.
 */
interface FixtureDataSource {
    val presets: List<ScenarioPreset>

    fun defaultPreset(): ScenarioPreset? = presets.firstOrNull()

    fun presetById(id: String?): ScenarioPreset? =
        presets.firstOrNull { it.id == id } ?: defaultPreset()

    fun readPlanBytes(presetId: String): ByteArray? = null

    fun readReceiptsBytes(presetId: String): ByteArray? = null

    fun artifactReader(presetId: String): ArtifactReader? = null

    fun readExternalPlanBytes(ref: String): ByteArray?

    fun readExternalReceiptsBytes(ref: String): ByteArray?

    fun externalArtifactReader(selection: ExternalEvidenceSelection): ArtifactReader

    fun resolveDisplayLabel(ref: String): String
}

/**
 * Production-safe, zero-permission read-only evidence reader supporting:
 * - Android Storage Access Framework (`content://` URIs via `ContentResolver`)
 * - Canonicalized local filesystem paths with strict symlink, non-regular-file,
 *   and mid-read mutation rejection.
 */
class SafAndCanonicalFileDataSource(
    private val context: Context,
) : FixtureDataSource {

    override val presets: List<ScenarioPreset> = emptyList()

    override fun readExternalPlanBytes(ref: String): ByteArray? = readBoundedJson(ref)

    override fun readExternalReceiptsBytes(ref: String): ByteArray? = readBoundedJson(ref)

    override fun externalArtifactReader(selection: ExternalEvidenceSelection): ArtifactReader =
        ArtifactReader { stage ->
            val explicitStageRef = selection.stageRefs[stage]?.trim().orEmpty()
            if (explicitStageRef.isNotEmpty()) {
                openArtifactRef(explicitStageRef)
            } else {
                val dirRef = selection.artifactsDirRef.trim()
                if (dirRef.isEmpty()) {
                    ArtifactReadResult.MissingOrUnreadable
                } else {
                    openStageFromCanonicalDir(dirRef, stage)
                }
            }
        }

    override fun resolveDisplayLabel(ref: String): String {
        val trimmed = ref.trim()
        if (trimmed.isEmpty()) return "Not selected"
        if (isSafContentUri(trimmed)) {
            val uri = Uri.parse(trimmed)
            val queried = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
            }.getOrNull()
            return queried?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: trimmed
        }
        return runCatching { Paths.get(trimmed).fileName?.toString() }.getOrNull() ?: trimmed
    }

    private fun readBoundedJson(ref: String): ByteArray? {
        val trimmed = ref.trim()
        if (trimmed.isEmpty() || '\u0000' in trimmed) return null
        if (isSafContentUri(trimmed)) {
            val uri = Uri.parse(trimmed)
            return runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    readBoundedBytes(stream, MAX_JSON_READ_BYTES)
                }
            }.getOrNull()
        }
        if (trimmed.contains("://")) return null
        val path = verifyCanonicalRegularFile(trimmed, expectedDir = null) ?: return null
        return runCatching {
            openStabilityCheckedStream(path).use { stream ->
                readBoundedBytes(stream, MAX_JSON_READ_BYTES)
            }
        }.getOrNull()
    }

    private fun openArtifactRef(ref: String): ArtifactReadResult {
        val trimmed = ref.trim()
        if (trimmed.isEmpty() || '\u0000' in trimmed) return ArtifactReadResult.MissingOrUnreadable
        if (isSafContentUri(trimmed)) {
            val uri = Uri.parse(trimmed)
            val probeOk = runCatching {
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }.getOrDefault(false)
            if (!probeOk) return ArtifactReadResult.MissingOrUnreadable
            return ArtifactReadResult.Available {
                context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Unable to open SAF artifact stream")
            }
        }
        if (trimmed.contains("://")) return ArtifactReadResult.MissingOrUnreadable
        val path = verifyCanonicalRegularFile(trimmed, expectedDir = null)
            ?: return ArtifactReadResult.MissingOrUnreadable
        return ArtifactReadResult.Available { openStabilityCheckedStream(path) }
    }

    private fun openStageFromCanonicalDir(dirRef: String, stage: String): ArtifactReadResult {
        if (dirRef.indexOf('\u0000') >= 0 || dirRef.contains("://")) {
            return ArtifactReadResult.MissingOrUnreadable
        }
        val dirPath = runCatching { Paths.get(dirRef).toAbsolutePath().normalize() }.getOrNull()
            ?: return ArtifactReadResult.MissingOrUnreadable
        if (Files.isSymbolicLink(dirPath) || !Files.isDirectory(dirPath, LinkOption.NOFOLLOW_LINKS)) {
            return ArtifactReadResult.MissingOrUnreadable
        }
        val dirReal = runCatching { dirPath.toRealPath() }.getOrNull()
            ?: return ArtifactReadResult.MissingOrUnreadable
        val candidate = dirPath.resolve("$stage.bin")
        val verified = verifyCanonicalRegularFile(candidate.toString(), expectedDir = dirReal)
            ?: return ArtifactReadResult.MissingOrUnreadable
        return ArtifactReadResult.Available { openStabilityCheckedStream(verified) }
    }

    private fun verifyCanonicalRegularFile(rawPath: String, expectedDir: Path?): Path? {
        if (rawPath.indexOf('\u0000') >= 0) return null
        val candidate = runCatching { Paths.get(rawPath).toAbsolutePath().normalize() }.getOrNull()
            ?: return null
        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) return null
        if (Files.isSymbolicLink(candidate)) return null
        if (!Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) return null

        val parent = candidate.parent ?: return null
        if (Files.isSymbolicLink(parent) || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            return null
        }
        val parentReal = runCatching { parent.toRealPath() }.getOrNull() ?: return null
        val fileReal = runCatching { candidate.toRealPath() }.getOrNull() ?: return null
        val fileName = candidate.fileName ?: return null
        if (parentReal.resolve(fileName) != fileReal) return null
        if (expectedDir != null && (fileReal.parent != expectedDir || fileReal.fileName != fileName)) {
            return null
        }
        return candidate
    }

    private fun openStabilityCheckedStream(path: Path): InputStream {
        val attrsBefore = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attrsBefore.isRegularFile || attrsBefore.isSymbolicLink) {
            throw IOException("Not a regular non-symlink file")
        }
        val rawStream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
        return object : FilterInputStream(rawStream) {
            private var closed = false

            private fun verifyUnchanged() {
                val attrsAfter = Files.readAttributes(
                    path,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
                if (!attrsAfter.isRegularFile ||
                    attrsAfter.isSymbolicLink ||
                    attrsAfter.size() != attrsBefore.size() ||
                    attrsAfter.lastModifiedTime() != attrsBefore.lastModifiedTime()
                ) {
                    throw IOException("Artifact file changed while reading")
                }
            }

            override fun read(): Int {
                val value = super.read()
                if (value == -1) verifyUnchanged()
                return value
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val count = super.read(b, off, len)
                if (count == -1) verifyUnchanged()
                return count
            }

            override fun close() {
                if (!closed) {
                    closed = true
                    super.close()
                }
            }
        }
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val count = stream.read(buf, 0, toRead)
            if (count <= 0) break
            out.write(buf, 0, count)
            total += count
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_JSON_READ_BYTES = 1024 * 1024 + 1

        fun isSafContentUri(ref: String): Boolean =
            ref.trim().startsWith("content://", ignoreCase = true)
    }
}
