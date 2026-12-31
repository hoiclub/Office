package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.DocType
import com.example.domain.model.PrinterProtocol

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val fileName: String,
    val type: DocType,
    val localPath: String,
    val externalUri: String? = null,
    val lastModified: Long,
    val sizeBytes: Long,
    val isPinned: Boolean = false,
    val isReadOnly: Boolean = false,
    val summary: String = ""
)

@Entity(tableName = "printers")
data class PrinterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val protocol: PrinterProtocol,
    val isDefault: Boolean = false,
    val lastUsedAt: Long = System.currentTimeMillis()
)
