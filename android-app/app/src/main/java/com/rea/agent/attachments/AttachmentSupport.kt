package com.rea.agent.attachments

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.rea.agent.model.AttachmentKind
import com.rea.agent.model.ChatAttachmentRef
import com.rea.agent.model.PreparedAttachment
import com.rea.performance.MemoryBudget
import com.rea.performance.RamTier
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString

data class AttachmentBudget(
    val maxAttachmentsPerMessage: Int,
    val maxImageEdgePx: Int,
    val maxImageBytes: Int,
    val maxPdfBytes: Int,
    val maxPdfPreviewPages: Int,
    val maxTextBytes: Int,
    val maxTextChars: Int,
) {
    companion object {
        fun fromMemoryBudget(budget: MemoryBudget): AttachmentBudget =
            if (budget.tier == RamTier.CONSTRAINED_4GB) {
                AttachmentBudget(
                    maxAttachmentsPerMessage = 2,
                    maxImageEdgePx = budget.maxAttachmentImageEdgePx,
                    maxImageBytes = 320 * 1024,
                    maxPdfBytes = 2 * 1024 * 1024,
                    maxPdfPreviewPages = 2,
                    maxTextBytes = 64 * 1024,
                    maxTextChars = 16_000,
                )
            } else {
                AttachmentBudget(
                    maxAttachmentsPerMessage = 3,
                    maxImageEdgePx = budget.maxAttachmentImageEdgePx,
                    maxImageBytes = 512 * 1024,
                    maxPdfBytes = 4 * 1024 * 1024,
                    maxPdfPreviewPages = 3,
                    maxTextBytes = 128 * 1024,
                    maxTextChars = 24_000,
                )
            }
    }
}

object ImageSampleCalculator {
    fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        targetMaxEdge: Int,
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || targetMaxEdge <= 0) return 1
        var inSampleSize = 1
        val maxSourceEdge = maxOf(srcWidth, srcHeight)
        while ((maxSourceEdge / inSampleSize) > targetMaxEdge * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun calculateScaledDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxEdge: Int,
    ): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0) return 1 to 1
        val longest = maxOf(srcWidth, srcHeight)
        if (longest <= maxEdge) return srcWidth to srcHeight
        val scale = maxEdge.toDouble() / longest.toDouble()
        val w = (srcWidth * scale).toInt().coerceAtLeast(1)
        val h = (srcHeight * scale).toInt().coerceAtLeast(1)
        return w to h
    }
}

object AttachmentClassifier {
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "heic", "heif", "gif", "bmp")
    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml",
        "toml", "ini", "conf", "log", "kt", "kts", "java", "py", "js", "ts",
        "html", "css", "sh", "sql", "gradle", "properties",
    )
    private val TEXT_MIME_TYPES = setOf(
        "application/json",
        "application/xml",
        "application/javascript",
        "application/x-javascript",
        "application/x-typescript",
        "application/x-python-code",
        "application/rtf",
        "application/csv",
    )

    fun classify(mimeType: String?, displayName: String): AttachmentKind? {
        val normalizedMime = mimeType?.lowercase(Locale.US)?.substringBefore(';')?.trim().orEmpty()
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            normalizedMime.startsWith("image/") || ext in IMAGE_EXTENSIONS -> AttachmentKind.IMAGE
            normalizedMime == "application/pdf" || ext == "pdf" -> AttachmentKind.PDF
            normalizedMime.startsWith("text/") || normalizedMime in TEXT_MIME_TYPES || ext in TEXT_EXTENSIONS ->
                AttachmentKind.TEXT_DOCUMENT
            else -> null
        }
    }
}

sealed interface TextExtractionOutcome {
    data class Success(
        val text: String,
        val wasTruncated: Boolean,
        val bytesRead: Int,
    ) : TextExtractionOutcome

    data class Failure(val reason: String) : TextExtractionOutcome
}

object AttachmentTextExtractor {
    fun extractBoundedUtf8(
        input: InputStream,
        maxBytes: Int,
        maxChars: Int,
    ): TextExtractionOutcome {
        val byteLimit = maxBytes.coerceAtLeast(256)
        val charLimit = maxChars.coerceAtLeast(100)
        val buffer = ByteArray(4096)
        val collected = ByteArrayOutputStream()
        var reachedByteLimit = false

        while (true) {
            val remaining = (byteLimit + 1) - collected.size()
            if (remaining <= 0) {
                reachedByteLimit = true
                break
            }
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            collected.write(buffer, 0, read)
        }

        val rawBytes = collected.toByteArray()
        if (rawBytes.isEmpty()) {
            return TextExtractionOutcome.Failure("Selected document is empty.")
        }
        val inspectCount = minOf(rawBytes.size, 2048)
        for (i in 0 until inspectCount) {
            if (rawBytes[i].toInt() == 0) {
                return TextExtractionOutcome.Failure("Binary content is not supported as a text document.")
            }
        }
        val decodeSlice = if (rawBytes.size > byteLimit) rawBytes.copyOf(byteLimit) else rawBytes
        val decoded = String(decodeSlice, StandardCharsets.UTF_8)
        val truncatedByChars = decoded.length > charLimit
        val wasTruncated = reachedByteLimit || truncatedByChars
        val text = if (truncatedByChars) {
            decoded.take(charLimit) + "\n[Truncated for mobile memory limit]"
        } else if (wasTruncated) {
            "$decoded\n[Truncated for mobile memory limit]"
        } else {
            decoded
        }
        return TextExtractionOutcome.Success(
            text = text,
            wasTruncated = wasTruncated,
            bytesRead = decodeSlice.size,
        )
    }
}

sealed interface AttachmentProcessResult {
    data class Ready(val attachment: PreparedAttachment) : AttachmentProcessResult
    data class Error(val message: String) : AttachmentProcessResult
}

object AndroidAttachmentProcessor {
    suspend fun processUri(
        context: Context,
        uri: Uri,
        memoryBudget: MemoryBudget,
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): AttachmentProcessResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val attachmentBudget = AttachmentBudget.fromMemoryBudget(memoryBudget)
        val (displayName, reportedSize) = queryFileMeta(context, uri)
        val detectedMime = resolver.getType(uri)
        val kind = AttachmentClassifier.classify(detectedMime, displayName)
            ?: return@withContext AttachmentProcessResult.Error(
                "Unsupported file type for \"$displayName\". Pick an image, PDF, or text/code document.",
            )

        val resolvedMime = when (kind) {
            AttachmentKind.IMAGE -> detectedMime?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
            AttachmentKind.PDF -> "application/pdf"
            AttachmentKind.TEXT_DOCUMENT -> detectedMime?.takeIf { it.isNotBlank() } ?: "text/plain"
        }

        when (kind) {
            AttachmentKind.IMAGE -> processImage(uri, displayName, attachmentBudget, memoryBudget.preferRgb565, idGenerator, context)
            AttachmentKind.TEXT_DOCUMENT -> processTextDocument(uri, displayName, resolvedMime, reportedSize, attachmentBudget, idGenerator, context)
            AttachmentKind.PDF -> processPdf(uri, displayName, reportedSize, attachmentBudget, idGenerator, context)
        }
    }

    private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "attachment"
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            name = cursor.getString(nameIdx).ifBlank { name }
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }
        }
        return name to size
    }

    private fun processImage(
        uri: Uri,
        displayName: String,
        budget: AttachmentBudget,
        preferRgb565: Boolean,
        idGenerator: () -> String,
        context: Context,
    ): AttachmentProcessResult {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return AttachmentProcessResult.Error("Cannot open image stream.")

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return AttachmentProcessResult.Error("Could not decode image dimensions for \"$displayName\".")
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = ImageSampleCalculator.calculateInSampleSize(
                srcWidth = bounds.outWidth,
                srcHeight = bounds.outHeight,
                targetMaxEdge = budget.maxImageEdgePx,
            )
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }

        var decoded: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return AttachmentProcessResult.Error("Unable to decode image \"$displayName\".")

            val (targetW, targetH) = ImageSampleCalculator.calculateScaledDimensions(
                srcWidth = decoded.width,
                srcHeight = decoded.height,
                maxEdge = budget.maxImageEdgePx,
            )
            val workingBitmap = if (targetW != decoded.width || targetH != decoded.height) {
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also { scaled = it }
            } else {
                decoded
            }

            val output = ByteArrayOutputStream()
            val qualities = intArrayOf(84, 72, 58)
            for (quality in qualities) {
                output.reset()
                workingBitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
                if (output.size() <= budget.maxImageBytes) break
            }
            if (output.size() > budget.maxImageBytes) {
                return AttachmentProcessResult.Error(
                    "Compressed image still exceeds ${(budget.maxImageBytes / 1024)} KB mobile limit.",
                )
            }
            val jpegBytes = output.toByteArray()
            val ref = ChatAttachmentRef(
                id = idGenerator(),
                displayName = displayName,
                mimeType = "image/jpeg",
                sizeBytes = jpegBytes.size.toLong(),
                kind = AttachmentKind.IMAGE,
                previewLabel = "${targetW}x${targetH} · ${jpegBytes.size / 1024} KB",
            )
            AttachmentProcessResult.Ready(
                PreparedAttachment(
                    ref = ref,
                    inlineBase64 = jpegBytes.toByteString().base64(),
                ),
            )
        } catch (error: OutOfMemoryError) {
            AttachmentProcessResult.Error("Not enough RAM to decode \"$displayName\". Pick a smaller image.")
        } finally {
            if (scaled != null && scaled !== decoded) {
                scaled?.recycle()
            }
            decoded?.recycle()
        }
    }

    private fun processTextDocument(
        uri: Uri,
        displayName: String,
        mimeType: String,
        reportedSize: Long,
        budget: AttachmentBudget,
        idGenerator: () -> String,
        context: Context,
    ): AttachmentProcessResult {
        val outcome = context.contentResolver.openInputStream(uri)?.use { stream ->
            AttachmentTextExtractor.extractBoundedUtf8(stream, budget.maxTextBytes, budget.maxTextChars)
        } ?: return AttachmentProcessResult.Error("Cannot open document \"$displayName\".")

        return when (outcome) {
            is TextExtractionOutcome.Failure -> AttachmentProcessResult.Error(outcome.reason)
            is TextExtractionOutcome.Success -> {
                val effectiveSize = if (reportedSize > 0L) reportedSize else outcome.bytesRead.toLong()
                val label = if (outcome.wasTruncated) {
                    "${outcome.text.length} chars (truncated)"
                } else {
                    "${outcome.text.length} chars"
                }
                AttachmentProcessResult.Ready(
                    PreparedAttachment(
                        ref = ChatAttachmentRef(
                            id = idGenerator(),
                            displayName = displayName,
                            mimeType = mimeType,
                            sizeBytes = effectiveSize,
                            kind = AttachmentKind.TEXT_DOCUMENT,
                            previewLabel = label,
                        ),
                        extractedText = outcome.text,
                    ),
                )
            }
        }
    }

    private fun processPdf(
        uri: Uri,
        displayName: String,
        reportedSize: Long,
        budget: AttachmentBudget,
        idGenerator: () -> String,
        context: Context,
    ): AttachmentProcessResult {
        if (reportedSize > budget.maxPdfBytes) {
            return AttachmentProcessResult.Error(
                "PDF exceeds ${(budget.maxPdfBytes / (1024 * 1024))} MB device limit.",
            )
        }
        val readOutcome = context.contentResolver.openInputStream(uri)?.use { input ->
            AttachmentBytesReader.readBounded(input, budget.maxPdfBytes)
        } ?: return AttachmentProcessResult.Error("Cannot read PDF \"$displayName\".")

        val bytes = when (readOutcome) {
            BoundedReadResult.TooLarge ->
                return AttachmentProcessResult.Error(
                    "PDF exceeds ${(budget.maxPdfBytes / (1024 * 1024))} MB device limit.",
                )
            is BoundedReadResult.Bytes -> readOutcome.data
        }
        val pageCount = countPdfPages(context.contentResolver.openFileDescriptor(uri, "r"))
        val label = buildString {
            append("${bytes.size / 1024} KB")
            if (pageCount > 0) append(" · $pageCount p")
        }
        return AttachmentProcessResult.Ready(
            PreparedAttachment(
                ref = ChatAttachmentRef(
                    id = idGenerator(),
                    displayName = displayName,
                    mimeType = "application/pdf",
                    sizeBytes = bytes.size.toLong(),
                    kind = AttachmentKind.PDF,
                    previewLabel = label,
                ),
                inlineBase64 = bytes.toByteString().base64(),
            ),
        )
    }

    private fun countPdfPages(pfd: ParcelFileDescriptor?): Int {
        if (pfd == null) return 0
        return runCatching {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer -> renderer.pageCount }
            }
        }.getOrDefault(0)
    }
}

sealed interface BoundedReadResult {
    data class Bytes(val data: ByteArray) : BoundedReadResult
    data object TooLarge : BoundedReadResult
}

object AttachmentBytesReader {
    fun readBounded(input: InputStream, maxBytes: Int): BoundedReadResult {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            if (out.size() + read > maxBytes) return BoundedReadResult.TooLarge
            out.write(buf, 0, read)
        }
        return BoundedReadResult.Bytes(out.toByteArray())
    }
}
