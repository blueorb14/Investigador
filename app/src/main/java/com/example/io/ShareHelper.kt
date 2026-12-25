package com.example.io

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.ResearchRecord
import java.io.File

object ShareHelper {

    fun copyMarkdownToClipboard(context: Context, record: ResearchRecord) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(record.title, DocumentFormatter.toMarkdown(record))
        clipboard.setPrimaryClip(clip)
    }

    fun shareMarkdown(context: Context, record: ResearchRecord): Result<Unit> {
        return try {
            val fileName = DocumentFormatter.sanitizeFileName(record.title, "md")
            val file = writeExportFile(context, fileName, DocumentFormatter.toMarkdown(record).toByteArray(Charsets.UTF_8))
            launchShareSheet(context, file, "text/markdown", record.title)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun shareRhub(
        context: Context,
        record: ResearchRecord,
        rhubManager: RhubFormatManager = RhubFormatManager()
    ): Result<Unit> {
        return try {
            val fileName = DocumentFormatter.sanitizeFileName(record.title, "rhub")
            val bytes = rhubManager.exportToBytes(record)
            val file = writeExportFile(context, fileName, bytes)
            launchShareSheet(context, file, "application/zip", "${record.title} (.rhub)")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "documento"
    }

    fun isAllowedExternalScheme(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val scheme = java.net.URI(trimmed).scheme?.lowercase()
            scheme == "http" || scheme == "https"
        } catch (_: Exception) {
            false
        }
    }

    fun openExternalUrl(context: Context, url: String): Result<Unit> {
        if (!isAllowedExternalScheme(url)) {
            return Result.failure(IllegalArgumentException("Solo se pueden abrir enlaces HTTP o HTTPS."))
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeExportFile(context: Context, fileName: String, content: ByteArray): File {
        val dir = File(context.cacheDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        file.writeBytes(content)
        return file
    }

    private fun launchShareSheet(context: Context, file: File, mimeType: String, subject: String) {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Compartir investigación").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
