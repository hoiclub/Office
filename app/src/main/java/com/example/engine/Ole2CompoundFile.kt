package com.example.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure-Kotlin MS-CFB (OLE2 Compound File Binary) reader for legacy Microsoft Office
 * formats (.xls BIFF8/BIFF5 and .doc 97-2003). Zero external dependencies.
 */
class Ole2CompoundFile private constructor(
    private val data: ByteArray,
    private val sectorSize: Int,
    private val miniSectorSize: Int,
    private val miniCutoff: Int,
    private val fat: IntArray,
    private val miniFat: IntArray,
    private val miniStream: ByteArray,
    private val entries: List<DirectoryEntry>
) {
    data class DirectoryEntry(
        val name: String,
        val objectType: Int,
        val startSector: Int,
        val size: Long
    )

    fun listStreamNames(): List<String> = entries
        .filter { it.objectType == 2 }
        .map { it.name }

    fun getStream(vararg candidateNames: String): ByteArray? {
        for (candidate in candidateNames) {
            val entry = entries.firstOrNull {
                it.objectType == 2 && it.name.equals(candidate, ignoreCase = true)
            } ?: continue
            return if (entry.size < miniCutoff && miniStream.isNotEmpty() && entry.startSector >= 0) {
                readMiniStreamChain(entry.startSector, entry.size.toInt())
            } else {
                readRegularStreamChain(data, sectorSize, fat, entry.startSector, entry.size.toInt())
            }
        }
        return null
    }

    private fun readMiniStreamChain(startSector: Int, size: Int): ByteArray {
        if (size <= 0 || startSector < 0) return ByteArray(0)
        val out = ByteArray(size)
        var written = 0
        var sid = startSector
        val visited = HashSet<Int>()
        while (sid >= 0 && written < size && visited.add(sid)) {
            val offset = sid * miniSectorSize
            if (offset < 0 || offset >= miniStream.size) break
            val toCopy = min(miniSectorSize, min(size - written, miniStream.size - offset))
            System.arraycopy(miniStream, offset, out, written, toCopy)
            written += toCopy
            sid = if (sid in miniFat.indices) miniFat[sid] else END_OF_CHAIN
        }
        return if (written == size) out else out.copyOf(written)
    }

    companion object {
        private const val END_OF_CHAIN = -2
        private const val FREE_SECT = -1
        private val MAGIC = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )

        fun isOle2(bytes: ByteArray): Boolean {
            if (bytes.size < 512) return false
            for (i in MAGIC.indices) {
                if (bytes[i] != MAGIC[i]) return false
            }
            return true
        }

        fun parse(bytes: ByteArray): Ole2CompoundFile? {
            if (!isOle2(bytes)) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val majorVersion = bb.getShort(0x1A).toInt() and 0xFFFF
            val sectorShift = (bb.getShort(0x1E).toInt() and 0xFFFF).coerceIn(9, 14)
            val miniShift = (bb.getShort(0x20).toInt() and 0xFFFF).coerceIn(4, 10)
            val sectorSize = 1 shl sectorShift
            val miniSectorSize = 1 shl miniShift

            val numFatSectors = bb.getInt(0x2C).coerceAtLeast(0)
            val firstDirSid = bb.getInt(0x30)
            val miniCutoff = bb.getInt(0x38).let { if (it <= 0) 4096 else it }
            val firstMiniFatSid = bb.getInt(0x3C)
            val numMiniFatSectors = bb.getInt(0x40).coerceAtLeast(0)
            val firstDifatSid = bb.getInt(0x44)
            val numDifatSectors = bb.getInt(0x48).coerceAtLeast(0)

            // Collect FAT sector IDs from header (109 slots) + DIFAT chain
            val fatSectorIds = ArrayList<Int>(numFatSectors.coerceAtLeast(109))
            for (i in 0 until 109) {
                val sid = bb.getInt(0x4C + i * 4)
                if (sid >= 0) fatSectorIds.add(sid)
            }

            var difatSid = firstDifatSid
            var difatCount = 0
            val difatVisited = HashSet<Int>()
            val intsPerSector = sectorSize / 4
            while (difatSid >= 0 && difatCount < numDifatSectors + 64 && difatVisited.add(difatSid)) {
                val off = sectorOffset(difatSid, sectorSize)
                if (off < 0 || off + sectorSize > bytes.size) break
                for (i in 0 until intsPerSector - 1) {
                    val sid = bb.getInt(off + i * 4)
                    if (sid >= 0) fatSectorIds.add(sid)
                }
                difatSid = bb.getInt(off + (intsPerSector - 1) * 4)
                difatCount++
            }

            if (fatSectorIds.isEmpty()) return null
            val fat = IntArray(fatSectorIds.size * intsPerSector) { FREE_SECT }
            fatSectorIds.forEachIndexed { idx, sid ->
                val off = sectorOffset(sid, sectorSize)
                if (off >= 0 && off + sectorSize <= bytes.size) {
                    for (i in 0 until intsPerSector) {
                        fat[idx * intsPerSector + i] = bb.getInt(off + i * 4)
                    }
                }
            }

            // Directory stream
            val dirBytes = readRegularStreamChain(bytes, sectorSize, fat, firstDirSid, -1)
            val entries = parseDirectory(dirBytes, majorVersion >= 4)
            if (entries.isEmpty()) return null

            val rootEntry = entries.firstOrNull { it.objectType == 5 } ?: entries.first()
            val miniStream = if (rootEntry.startSector >= 0 && rootEntry.size > 0) {
                readRegularStreamChain(bytes, sectorSize, fat, rootEntry.startSector, rootEntry.size.toInt())
            } else {
                ByteArray(0)
            }

            val miniFatBytes = if (firstMiniFatSid >= 0 && numMiniFatSectors > 0) {
                readRegularStreamChain(bytes, sectorSize, fat, firstMiniFatSid, numMiniFatSectors * sectorSize)
            } else {
                ByteArray(0)
            }
            val miniFat = IntArray(miniFatBytes.size / 4)
            if (miniFat.isNotEmpty()) {
                val mbb = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
                for (i in miniFat.indices) {
                    miniFat[i] = mbb.getInt(i * 4)
                }
            }

            return Ole2CompoundFile(
                data = bytes,
                sectorSize = sectorSize,
                miniSectorSize = miniSectorSize,
                miniCutoff = miniCutoff,
                fat = fat,
                miniFat = miniFat,
                miniStream = miniStream,
                entries = entries
            )
        }

        private fun sectorOffset(sid: Int, sectorSize: Int): Int {
            val pos = 512L + sid.toLong() * sectorSize.toLong()
            return if (pos < 512L || pos > Int.MAX_VALUE) -1 else pos.toInt()
        }

        private fun readRegularStreamChain(
            data: ByteArray,
            sectorSize: Int,
            fat: IntArray,
            startSector: Int,
            expectedSize: Int
        ): ByteArray {
            if (startSector < 0) return ByteArray(0)
            val maxBytes = if (expectedSize > 0) min(expectedSize, data.size) else data.size
            val chunks = ArrayList<ByteArray>()
            var total = 0
            var sid = startSector
            val visited = HashSet<Int>()
            while (sid >= 0 && visited.add(sid)) {
                val off = sectorOffset(sid, sectorSize)
                if (off < 0 || off >= data.size) break
                val avail = min(sectorSize, data.size - off)
                val take = if (expectedSize > 0) min(avail, maxBytes - total) else avail
                if (take <= 0) break
                chunks.add(data.copyOfRange(off, off + take))
                total += take
                if (expectedSize > 0 && total >= maxBytes) break
                sid = if (sid in fat.indices) fat[sid] else END_OF_CHAIN
            }
            val out = ByteArray(total)
            var pos = 0
            for (c in chunks) {
                System.arraycopy(c, 0, out, pos, c.size)
                pos += c.size
            }
            return out
        }

        private fun parseDirectory(dirBytes: ByteArray, allow64BitSize: Boolean): List<DirectoryEntry> {
            val count = dirBytes.size / 128
            val out = ArrayList<DirectoryEntry>(count)
            val bb = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                val base = i * 128
                val objType = dirBytes[base + 0x42].toInt() and 0xFF
                if (objType == 0) continue
                val nameLen = (bb.getShort(base + 0x40).toInt() and 0xFFFF).coerceIn(0, 64)
                val charByteLen = (nameLen - 2).coerceAtLeast(0)
                val name = if (charByteLen > 0) {
                    String(dirBytes, base, charByteLen, Charsets.UTF_16LE)
                } else {
                    ""
                }
                val startSid = bb.getInt(base + 0x74)
                val lowSize = bb.getInt(base + 0x78).toLong() and 0xFFFFFFFFL
                val highSize = if (allow64BitSize && dirBytes.size >= base + 0x80) {
                    (bb.getInt(base + 0x7C).toLong() and 0xFFFFFFFFL)
                } else 0L
                val size = if (highSize > 0 && highSize < 0x100) (highSize shl 32) or lowSize else lowSize
                out.add(DirectoryEntry(name = name, objectType = objType, startSector = startSid, size = size))
            }
            return out
        }
    }
}
