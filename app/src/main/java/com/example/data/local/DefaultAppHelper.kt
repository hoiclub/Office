package com.example.data.local

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordParagraph
import com.example.engine.DocxEngine
import com.example.engine.PdfExporter
import com.example.engine.XlsxEngine
import java.io.File
import java.io.FileOutputStream

enum class DefaultDocCategory(
    val label: String,
    val shortLabel: String,
    val mimeType: String,
    val extension: String
) {
    WORD(
        label = "Tài liệu Word (.docx, .doc)",
        shortLabel = "Word",
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        extension = "docx"
    ),
    EXCEL(
        label = "Bảng tính Excel (.xlsx, .xls)",
        shortLabel = "Excel",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        extension = "xlsx"
    ),
    PDF(
        label = "Tài liệu PDF (.pdf)",
        shortLabel = "PDF",
        mimeType = "application/pdf",
        extension = "pdf"
    )
}

sealed class DefaultHandlerStatus {
    data object OfficeIsDefault : DefaultHandlerStatus()
    data object ChooserReady : DefaultHandlerStatus()
    data class OtherAppIsDefault(
        val packageName: String,
        val appLabel: String
    ) : DefaultHandlerStatus()
}

object DefaultAppHelper {

    fun inspectDefaultStatuses(context: Context): Map<DefaultDocCategory, DefaultHandlerStatus> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        return DefaultDocCategory.entries.associateWith { category ->
            val probeIntent = buildProbeViewIntent(context, category)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(
                    probeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            val pkg = resolved?.activityInfo?.packageName
            when {
                pkg == null ||
                    pkg == "android" ||
                    pkg == "com.android.intentresolver" ||
                    pkg == "com.android.internal.app" -> DefaultHandlerStatus.ChooserReady
                pkg == selfPkg -> DefaultHandlerStatus.OfficeIsDefault
                else -> {
                    val label = runCatching {
                        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getApplicationInfo(pkg, 0)
                        }
                        pm.getApplicationLabel(appInfo).toString()
                    }.getOrDefault(pkg)
                    DefaultHandlerStatus.OtherAppIsDefault(packageName = pkg, appLabel = label)
                }
            }
        }
    }

    /**
     * Launches a genuine ACTION_VIEW intent for a tiny local probe file so Android displays
     * the system "Open with Office -> Always (Luôn luôn)" selector if no other default is locked.
     */
    fun launchSystemDefaultChooser(context: Context, category: DefaultDocCategory): Boolean {
        return runCatching {
            val intent = buildProbeViewIntent(context, category).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Opens system App Info / Open-by-default settings for Office or for a competing app so the
     * user can tap "Xóa giá trị mặc định" (Clear defaults).
     */
    fun openAppDefaultSettings(
        context: Context,
        targetPackageName: String = context.packageName
    ) {
        val pkgUri = android.net.Uri.fromParts("package", targetPackageName, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && targetPackageName == context.packageName) {
            val openByDefaultIntent = Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkgUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(openByDefaultIntent) }.isSuccess) {
                return
            }
        }
        val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(detailsIntent) }
    }

    private fun buildProbeViewIntent(context: Context, category: DefaultDocCategory): Intent {
        val probeFile = ensureProbeFile(context, category)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", probeFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, category.mimeType)
            addCategory(Intent.CATEGORY_DEFAULT)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun ensureProbeFile(context: Context, category: DefaultDocCategory): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "mac_dinh_${category.name.lowercase()}.${category.extension}")
        if (file.exists() && file.length() > 64L) return file

        val wordProbe = WordDocumentModel(
            title = "Tài liệu mẫu Office",
            blocks = listOf(WordBlock.Paragraph(WordParagraph(text = "Office — Mở tệp mặc định")))
        )
        FileOutputStream(file).use { out ->
            when (category) {
                DefaultDocCategory.WORD -> DocxEngine.writeDocx(wordProbe, out)
                DefaultDocCategory.EXCEL -> {
                    val sheet = ExcelSheet(
                        name = "Sheet1",
                        cells = mapOf((0 to 0) to ExcelCell(0, 0, "Office"))
                    )
                    XlsxEngine.writeXlsx(ExcelWorkbookModel("Bảng tính mẫu", listOf(sheet)), out)
                }
                DefaultDocCategory.PDF -> PdfExporter.exportWordToPdf(wordProbe, out)
            }
        }
        return file
    }
}
