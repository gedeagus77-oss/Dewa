package com.example.data.util

import com.example.data.model.Resident
import com.example.data.model.ResidentStatus
import java.util.Locale

object CsvCodec {

    private val HEADERS = listOf(
        "id",
        "nama_warga",
        "alamat",
        "latitude",
        "longitude",
        "status",
        "no_hp",
        "foto_warga"
    )

    fun parseCsv(rawText: String): List<Resident> {
        return parseTableRows(parseRows(rawText))
    }

    fun parseTableRows(rows: List<List<String>>): List<Resident> {
        if (rows.isEmpty()) return emptyList()

        val firstRowLower = rows.first().map { it.trim().lowercase(Locale.ROOT) }
        val hasHeader = firstRowLower.any { it == "id" || it == "nama_warga" || it == "latitude" }

        val colIndex = if (hasHeader) {
            mapOf(
                "id" to firstRowLower.indexOf("id").takeIf { it >= 0 },
                "nama_warga" to firstRowLower.indexOf("nama_warga").takeIf { it >= 0 },
                "alamat" to firstRowLower.indexOf("alamat").takeIf { it >= 0 },
                "latitude" to firstRowLower.indexOf("latitude").takeIf { it >= 0 },
                "longitude" to firstRowLower.indexOf("longitude").takeIf { it >= 0 },
                "status" to firstRowLower.indexOf("status").takeIf { it >= 0 },
                "no_hp" to firstRowLower.indexOf("no_hp").takeIf { it >= 0 },
                "foto_warga" to firstRowLower.indexOf("foto_warga").takeIf { it >= 0 }
            )
        } else {
            mapOf(
                "id" to 0,
                "nama_warga" to 1,
                "alamat" to 2,
                "latitude" to 3,
                "longitude" to 4,
                "status" to 5,
                "no_hp" to 6,
                "foto_warga" to 7
            )
        }

        val dataRows = if (hasHeader) rows.drop(1) else rows
        val results = mutableListOf<Resident>()

        dataRows.forEachIndexed { idx, row ->
            fun cell(key: String, fallbackIdx: Int): String {
                val i = colIndex[key] ?: fallbackIdx
                return row.getOrNull(i)?.trim().orEmpty()
            }

            val code = cell("id", 0).ifEmpty {
                "WRG-${(idx + 1).toString().padStart(3, '0')}"
            }
            val nama = cell("nama_warga", 1)
            if (nama.isBlank()) return@forEachIndexed

            val alamat = cell("alamat", 2)
            val lat = parseCoordinate(cell("latitude", 3)) ?: return@forEachIndexed
            val lng = parseCoordinate(cell("longitude", 4)) ?: return@forEachIndexed
            val status = ResidentStatus.fromRaw(cell("status", 5)).label
            val noHpRaw = cell("no_hp", 6)
            val noHp = if (noHpRaw == "0") "" else noHpRaw
            val fotoUrl = cell("foto_warga", 7)
            val driveFileId = extractDriveFileId(fotoUrl).orEmpty()

            results += Resident(
                id = sanitizeDocumentId(code),
                code = code.take(32),
                namaWarga = nama.take(120),
                alamat = alamat.take(200),
                latitude = lat.coerceIn(-90.0, 90.0),
                longitude = lng.coerceIn(-180.0, 180.0),
                status = status,
                noHp = noHp.take(40),
                fotoWarga = fotoUrl.take(1500),
                driveFileId = driveFileId.take(200)
            )
        }
        return results
    }

    fun exportCsv(residents: List<Resident>, includePhone: Boolean = true): String {
        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",")).append("\r\n")
        residents.sortedBy { it.code }.forEach { r ->
            val values = listOf(
                r.code,
                r.namaWarga,
                r.alamat,
                String.format(Locale.US, "%.6f", r.latitude),
                String.format(Locale.US, "%.6f", r.longitude),
                r.statusEnum.label,
                if (includePhone) r.noHp else "",
                r.fotoWarga
            )
            sb.append(values.joinToString(",") { escapeCsvField(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun parseCoordinate(raw: String): Double? {
        val cleaned = raw.trim().replace(',', '.')
        return cleaned.toDoubleOrNull()
    }

    fun sanitizeDocumentId(code: String): String {
        val cleaned = code.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return cleaned.ifEmpty { "WRG_${System.currentTimeMillis()}" }.take(120)
    }

    fun extractDriveFileId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val filePattern = Regex("drive\\.google\\.com/file/d/([a-zA-Z0-9_\\-]+)")
        filePattern.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        val openPattern = Regex("[?&]id=([a-zA-Z0-9_\\-]+)")
        openPattern.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun toDisplayImageUrl(fotoWarga: String): String {
        if (fotoWarga.isBlank()) return ""
        val driveId = extractDriveFileId(fotoWarga)
        return if (driveId != null) {
            "https://drive.google.com/thumbnail?id=$driveId&sz=w1000"
        } else {
            fotoWarga
        }
    }

    private fun escapeCsvField(field: String): String {
        val needsQuotes = field.contains(',') || field.contains('"') ||
            field.contains('\n') || field.contains('\r')
        return if (needsQuotes) {
            "\"${field.replace("\"", "\"\"")}\""
        } else {
            field
        }
    }

    private fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = text.length

        while (i < len) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text[i + 1] == '"') {
                        currentField.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    currentField.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(currentField.toString())
                        currentField.clear()
                    }
                    '\r' -> {
                        if (i + 1 < len && text[i + 1] == '\n') i++
                        currentRow.add(currentField.toString())
                        currentField.clear()
                        if (currentRow.any { it.isNotEmpty() }) {
                            rows.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow.add(currentField.toString())
                        currentField.clear()
                        if (currentRow.any { it.isNotEmpty() }) {
                            rows.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    else -> currentField.append(ch)
                }
            }
            i++
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            if (currentRow.any { it.isNotEmpty() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }
}
