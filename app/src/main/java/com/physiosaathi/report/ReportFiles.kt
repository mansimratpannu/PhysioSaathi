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
    fun newReportFile(context: Context, patientName: String, toDay: Long): File {
        val dir = reportsDir(context).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, fileName(patientName, toDay))
    }

    /** The name the doctor sees in their chat. With the patient's in it, two patients' reports can be told apart. */
    internal fun fileName(patientName: String, toDay: Long): String {
        val who = patientName.trim().replace(NOT_IN_A_FILE_NAME, "_").trim('_').take(40)
        return listOf("PhysioSaathi_Report", who, LocalDate.ofEpochDay(toDay).toString())
            .filter { it.isNotEmpty() }
            .joinToString("_") + ".pdf"
    }

    /** Anything but letters (with their vowel signs, for Hindi and Punjabi) and digits. */
    private val NOT_IN_A_FILE_NAME = Regex("""[^\p{L}\p{M}\p{N}]+""")

    /**
     * Deletes every saved report. Used by "Clear all data": the PDF holds the patient's name and
     * how well they kept to the plan, so it has to go with the database rather than sit in the
     * cache until the next report replaces it.
     */
    fun deleteAll(context: Context) {
        reportsDir(context).deleteRecursively()
    }

    private fun reportsDir(context: Context) = File(context.cacheDir, "reports")

    /** Renders every page of the PDF into a picture [widthPx] wide, sharp enough to read when made larger. */
    fun renderPages(file: File, widthPx: Int = 1600): List<Bitmap> =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                (0 until renderer.pageCount).map { index ->
                    renderer.openPage(index).use { page ->
                        createBitmap(widthPx, widthPx * page.height / page.width).also { bitmap ->
                            bitmap.eraseColor(Color.WHITE)   // PDF pages are transparent by default
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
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
