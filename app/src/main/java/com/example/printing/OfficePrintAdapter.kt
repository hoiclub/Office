package com.example.printing

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.FileOutputStream

class OfficePrintAdapter(
    private val documentName: String,
    private val pdfBytesProvider: () -> ByteArray
) : PrintDocumentAdapter() {

    private var cachedPdfBytes: ByteArray? = null

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        try {
            cachedPdfBytes = pdfBytesProvider()
            val info = PrintDocumentInfo.Builder(documentName)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                .build()
            callback.onLayoutFinished(info, true)
        } catch (e: Exception) {
            callback.onLayoutFailed(e.localizedMessage ?: "Không thể chuẩn bị bản in")
        }
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onWriteCancelled()
            return
        }
        try {
            val bytes = cachedPdfBytes ?: pdfBytesProvider()
            FileOutputStream(destination.fileDescriptor).use { out ->
                out.write(bytes)
            }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            callback.onWriteFailed(e.message)
        }
    }

    companion object {
        fun startSystemPrint(
            context: Context,
            jobName: String,
            landscape: Boolean = false,
            paperSize: com.example.domain.model.PaperSizeOption = com.example.domain.model.PaperSizeOption.A4,
            pdfBytesProvider: () -> ByteArray
        ) {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
            val baseMedia = when (paperSize) {
                com.example.domain.model.PaperSizeOption.A4 -> PrintAttributes.MediaSize.ISO_A4
                com.example.domain.model.PaperSizeOption.LETTER -> PrintAttributes.MediaSize.NA_LETTER
            }
            val builder = PrintAttributes.Builder()
                .setMediaSize(if (landscape) baseMedia.asLandscape() else baseMedia.asPortrait())
            printManager.print(
                jobName,
                OfficePrintAdapter(jobName, pdfBytesProvider),
                builder.build()
            )
        }
    }
}
