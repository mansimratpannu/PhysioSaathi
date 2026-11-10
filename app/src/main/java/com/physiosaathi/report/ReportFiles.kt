package com.physiosaathi.report

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.physiosaathi.util.startActivitySafely
import java.io.File
import java.time.LocalDate

/** Where reports are saved, how they are previewed and how they are shared. */
object ReportFiles {

    /** A fresh file in the app's private cache. Older reports are deleted first (we keep only the latest). */
    fun newReportFile(context: Context, toDay: Long): File {
        val dir = reportsDir(context).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "PhysioSaathi_Report_${LocalDate.ofEpochDay(toDay)}.pdf")
    }

    /**
     * Deletes every saved report. Used by "Clear all data": the PDF holds the patient's name and
     * how well they kept to the plan, so it has to go with the database rather than sit in the
     * cache until the next report replaces it.
     */
    fun deleteAll(context: Context) {
        reportsDir(context).deleteRecursively()
    }

    private fun reportsDir(context: Context) = File(context.cacheDir, "reports")

    /** Renders page 1 of the PDF into a picture [widthPx] wide, for the on-screen preview. */
    fun renderPreview(file: File, widthPx: Int = 1000): Bitmap =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                renderer.openPage(0).use { page ->
                    val heightPx = widthPx * page.height / page.width
                    createBitmap(widthPx, heightPx).also { bitmap ->
                        bitmap.eraseColor(Color.WHITE)   // PDF pages are transparent by default
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }

    /**
     * Opens Android's share sheet with the PDF attached. The patient picks WhatsApp
     * (or any other app). FileProvider gives that one app temporary read access to this file only.
     */
    fun share(context: Context, file: File, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivitySafely(Intent.createChooser(send, chooserTitle))
    }
}
