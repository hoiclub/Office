package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.TypeConverter
import com.example.domain.model.DocType
import com.example.domain.model.PrinterProtocol
import kotlinx.coroutines.flow.Flow

class OfficeTypeConverters {
    @TypeConverter
    fun fromDocType(value: DocType): String = value.name

    @TypeConverter
    fun toDocType(value: String): DocType = DocType.valueOf(value)

    @TypeConverter
    fun fromPrinterProtocol(value: PrinterProtocol): String = value.name

    @TypeConverter
    fun toPrinterProtocol(value: String): PrinterProtocol = PrinterProtocol.valueOf(value)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY isPinned DESC, lastModified DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DocumentEntity?

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(doc: DocumentEntity)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE documents SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE documents SET isReadOnly = :readOnly WHERE id = :id")
    suspend fun setReadOnly(id: String, readOnly: Boolean)
}

@Dao
interface PrinterDao {
    @Query("SELECT * FROM printers ORDER BY isDefault DESC, lastUsedAt DESC")
    fun observeAll(): Flow<List<PrinterEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(printer: PrinterEntity)

    @Query("DELETE FROM printers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE printers SET isDefault = (id = :id)")
    suspend fun setDefault(id: String)
}
