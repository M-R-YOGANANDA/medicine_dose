package com.smartdosing.app.domain.export

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.smartdosing.app.data.local.db.OperationLogEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportedFileResult(
    val file: File,
    val contentUri: Uri,
    val mimeType: String,
    val recordCount: Int
)

class LogExporter(private val context: Context) {

    private val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    private val fileTimestampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
    private val secretRegex = Regex("(?i)(password|authorization|basic\\s+)[=:\\s]+\\S+")

    private fun exportsDir(): File = File(context.filesDir, "exports").apply {
        if (!exists()) mkdirs()
    }

    fun exportCsv(logs: List<OperationLogEntity>): Result<ExportedFileResult> {
        return runCatching {
            val file = File(exportsDir(), "dosing_logs_${fileTimestampFormat.format(Date())}.csv")
            val sb = StringBuilder()
            sb.appendLine("DeviceLogId,Source,Timestamp,Category,OperationType,Values,Result,Status,ErrorCode,CachedAt")
            for (log in logs) {
                val ts = dateTimeFormat.format(Date(log.timestampEpochMs))
                val cachedAt = dateTimeFormat.format(Date(log.syncedAtEpochMs))
                sb.appendLine(
                    listOf(
                        csvEscape(log.deviceLogId),
                        csvEscape(log.source.label),
                        csvEscape(ts),
                        csvEscape(log.category.displayName),
                        csvEscape(redactSecrets(log.operationType)),
                        csvEscape(redactSecrets(log.relevantValues)),
                        csvEscape(redactSecrets(log.resultSummary)),
                        csvEscape(log.status.label),
                        csvEscape(log.errorCode ?: ""),
                        csvEscape(cachedAt)
                    ).joinToString(",")
                )
            }
            file.writeText(sb.toString(), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            ExportedFileResult(file, uri, "text/csv", logs.size)
        }
    }

    fun exportPdf(logs: List<OperationLogEntity>): Result<ExportedFileResult> {
        return runCatching {
            val file = File(exportsDir(), "dosing_logs_${fileTimestampFormat.format(Date())}.pdf")
            val doc = PdfDocument()

            val pageWidth = 595
            val pageHeight = 842
            val margin = 32f

            val titlePaint = Paint().apply {
                color = Color.rgb(15, 45, 82)
                textSize = 15f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subPaint = Paint().apply {
                color = Color.DKGRAY
                textSize = 9.5f
            }
            val headerPaint = Paint().apply {
                color = Color.rgb(15, 45, 82)
                textSize = 9f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = Paint().apply {
                color = Color.BLACK
                textSize = 8.5f
            }
            val linePaint = Paint().apply {
                color = Color.LTGRAY
                strokeWidth = 1f
            }

            var pageNumber = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = 44f

            fun drawPageHeader() {
                canvas.drawText("Smart Medicine Dosing System - Cached Operation Logs", margin, y, titlePaint)
                y += 16f
                canvas.drawText(
                    "Exported: ${dateTimeFormat.format(Date())} | Records: ${logs.size}",
                    margin,
                    y,
                    subPaint
                )
                y += 12f
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 16f
            }

            drawPageHeader()

            for (log in logs) {
                if (y > pageHeight - 64f) {
                    doc.finishPage(page)
                    pageNumber += 1
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 44f
                    drawPageHeader()
                }

                val ts = dateTimeFormat.format(Date(log.timestampEpochMs))
                val errSuffix = log.errorCode?.let { " | Error: $it" } ?: ""
                canvas.drawText(
                    "[${log.source.label}] $ts | ${log.category.displayName} | ${log.status.label}$errSuffix",
                    margin,
                    y,
                    headerPaint
                )
                y += 11f
                canvas.drawText(
                    redactSecrets("${log.operationType} — ${log.relevantValues}").take(96),
                    margin,
                    y,
                    bodyPaint
                )
                y += 11f
                canvas.drawText(
                    "Result: ${redactSecrets(log.resultSummary)}".take(96),
                    margin,
                    y,
                    subPaint
                )
                y += 10f
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 12f
            }

            doc.finishPage(page)
            file.outputStream().use { out ->
                doc.writeTo(out)
            }
            doc.close()

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            ExportedFileResult(file, uri, "application/pdf", logs.size)
        }
    }

    private fun redactSecrets(input: String): String =
        secretRegex.replace(input, "$1=[REDACTED]")

    private fun csvEscape(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
