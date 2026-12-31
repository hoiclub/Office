package com.example.printing

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin RFC 8011 Internet Printing Protocol (IPP) client for local LAN & Wi-Fi Direct printers.
 */
object IppClient {

    data class IppResult(
        val success: Boolean,
        val statusCode: Int,
        val message: String
    )

    private const val IPP_VERSION_MAJOR: Byte = 2
    private const val IPP_VERSION_MINOR: Byte = 0
    private const val OP_PRINT_JOB: Short = 0x0002
    private const val OP_GET_PRINTER_ATTRS: Short = 0x000B

    private const val TAG_OPERATION_ATTRS: Byte = 0x01
    private const val TAG_END_OF_ATTRS: Byte = 0x03
    private const val TAG_INTEGER: Byte = 0x21
    private const val TAG_CHARSET: Byte = 0x47
    private const val TAG_NATURAL_LANG: Byte = 0x48
    private const val TAG_MIME_MEDIA_TYPE: Byte = 0x49
    private const val TAG_NAME_WITHOUT_LANG: Byte = 0x42
    private const val TAG_URI: Byte = 0x45

    private fun formatUrlHost(host: String): String {
        val trimmed = host.trim()
        return if (trimmed.contains(':') && !trimmed.startsWith("[")) "[$trimmed]" else trimmed
    }

    fun testPrinterConnection(host: String, port: Int = 631): IppResult {
        val urlHost = formatUrlHost(host)
        val printerUri = "ipp://$urlHost:$port/ipp/print"
        val payload = buildIppRequest(
            operationId = OP_GET_PRINTER_ATTRS,
            printerUri = printerUri,
            jobName = null,
            copies = 1,
            documentBytes = null
        )
        return sendIppRequest(urlHost, port, payload)
    }

    fun printPdfJob(
        host: String,
        port: Int = 631,
        jobName: String,
        copies: Int = 1,
        pdfBytes: ByteArray
    ): IppResult {
        val urlHost = formatUrlHost(host)
        val printerUri = "ipp://$urlHost:$port/ipp/print"
        val payload = buildIppRequest(
            operationId = OP_PRINT_JOB,
            printerUri = printerUri,
            jobName = jobName,
            copies = copies.coerceIn(1, 99),
            documentBytes = pdfBytes
        )
        return sendIppRequest(urlHost, port, payload)
    }

    private fun buildIppRequest(
        operationId: Short,
        printerUri: String,
        jobName: String?,
        copies: Int,
        documentBytes: ByteArray?
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        dos.writeByte(IPP_VERSION_MAJOR.toInt())
        dos.writeByte(IPP_VERSION_MINOR.toInt())
        dos.writeShort(operationId.toInt())
        dos.writeInt(1) // request-id

        dos.writeByte(TAG_OPERATION_ATTRS.toInt())
        writeStringAttr(dos, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(dos, TAG_NATURAL_LANG, "attributes-natural-language", "vi-vn")
        writeStringAttr(dos, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(dos, TAG_NAME_WITHOUT_LANG, "requesting-user-name", "OfficeApp")

        if (jobName != null) {
            writeStringAttr(dos, TAG_NAME_WITHOUT_LANG, "job-name", jobName)
            writeStringAttr(dos, TAG_MIME_MEDIA_TYPE, "document-format", "application/pdf")
            if (copies > 1) {
                writeIntAttr(dos, "copies", copies)
            }
        }

        dos.writeByte(TAG_END_OF_ATTRS.toInt())
        if (documentBytes != null) {
            dos.write(documentBytes)
        }
        dos.flush()
        return baos.toByteArray()
    }

    private fun writeStringAttr(dos: DataOutputStream, tag: Byte, name: String, value: String) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val valBytes = value.toByteArray(StandardCharsets.UTF_8)
        dos.writeByte(tag.toInt())
        dos.writeShort(nameBytes.size)
        dos.write(nameBytes)
        dos.writeShort(valBytes.size)
        dos.write(valBytes)
    }

    private fun writeIntAttr(dos: DataOutputStream, name: String, value: Int) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        dos.writeByte(TAG_INTEGER.toInt())
        dos.writeShort(nameBytes.size)
        dos.write(nameBytes)
        dos.writeShort(4)
        dos.writeInt(value)
    }

    private fun sendIppRequest(host: String, port: Int, payload: ByteArray): IppResult {
        val paths = listOf("/ipp/print", "/ipp/printer", "/printers/print", "/")
        var lastError = "Không thể kết nối tới $host:$port"

        for (path in paths) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("http://$host:$port$path")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4500
                    readTimeout = 8000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/ipp")
                    setRequestProperty("Accept", "application/ipp")
                    setFixedLengthStreamingMode(payload.size)
                }
                conn.outputStream.use { it.write(payload) }
                val httpCode = conn.responseCode
                val respBytes = runCatching {
                    (if (httpCode in 200..299) conn.inputStream else conn.errorStream)?.readBytes()
                }.getOrNull()

                if (httpCode in 200..299 && respBytes != null && respBytes.size >= 4) {
                    val ippStatus = ((respBytes[2].toInt() and 0xFF) shl 8) or (respBytes[3].toInt() and 0xFF)
                    val ok = ippStatus in 0x0000..0x00FF
                    return IppResult(
                        success = ok,
                        statusCode = ippStatus,
                        message = if (ok) {
                            "Kết nối IPP thành công tại $host:$port$path"
                        } else {
                            "Máy in phản hồi mã IPP: 0x${ippStatus.toString(16)}"
                        }
                    )
                } else {
                    lastError = "HTTP $httpCode tại $path"
                }
            } catch (e: Exception) {
                lastError = e.localizedMessage ?: "Lỗi kết nối mạng LAN"
            } finally {
                conn?.disconnect()
            }
        }
        return IppResult(success = false, statusCode = -1, message = lastError)
    }
}
