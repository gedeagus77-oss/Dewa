package com.example

import com.example.data.model.ResidentStatus
import com.example.data.util.CsvCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvCodecTest {

    @Test
    fun parseCsv_handlesIndonesianDecimalCommasAndDriveUrls() {
        val sampleCsv = """
            id,nama_warga,alamat,latitude,longitude,status,no_hp,foto_warga
            WRG-001,I Made Rumana (Kelihan Banjar),Dauh Uma,"-8,528974","115,316569",Krama Banjar,0811-1842-428,https://drive.google.com/file/d/1o2CymZfEPU49fH8P7d76Cn0GrD1TRHsw/view?usp=drivesdk
            WRG-005,I Kadek Darmawan,Kaje Kauh,"-8,527239","115,318846",Usaha,0,
        """.trimIndent()

        val parsed = CsvCodec.parseCsv(sampleCsv)
        assertEquals(2, parsed.size)

        val first = parsed[0]
        assertEquals("WRG-001", first.code)
        assertEquals("I Made Rumana (Kelihan Banjar)", first.namaWarga)
        assertEquals("Dauh Uma", first.alamat)
        assertEquals(-8.528974, first.latitude, 0.000001)
        assertEquals(115.316569, first.longitude, 0.000001)
        assertEquals(ResidentStatus.KRAMA_BANJAR, first.statusEnum)
        assertEquals("0811-1842-428", first.noHp)
        assertEquals("1o2CymZfEPU49fH8P7d76Cn0GrD1TRHsw", first.driveFileId)
        assertEquals(
            "https://drive.google.com/thumbnail?id=1o2CymZfEPU49fH8P7d76Cn0GrD1TRHsw&sz=w1000",
            CsvCodec.toDisplayImageUrl(first.fotoWarga)
        )

        val second = parsed[1]
        assertEquals("", second.noHp)
        assertEquals(ResidentStatus.USAHA, second.statusEnum)
    }

    @Test
    fun exportCsv_masksPhoneInPublicMode() {
        val sampleCsv = """
            id,nama_warga,alamat,latitude,longitude,status,no_hp,foto_warga
            WRG-001,I Made Rumana,Dauh Uma,-8.528974,115.316569,Krama Banjar,0811-1842-428,
        """.trimIndent()
        val parsed = CsvCodec.parseCsv(sampleCsv)

        val editorCsv = CsvCodec.exportCsv(parsed, includePhone = true)
        assertTrue(editorCsv.contains("0811-1842-428"))

        val publicCsv = CsvCodec.exportCsv(parsed, includePhone = false)
        assertTrue(!publicCsv.contains("0811-1842-428"))
    }

    @Test
    fun residentDiffAndThumbnailPreservation_worksCorrectly() {
        val sampleCsv = """
            id,nama_warga,alamat,latitude,longitude,status,no_hp,foto_warga
            WRG-005,I Kadek Darmawan,Kaje Kauh,"-8,527239","115,318846",Usaha,0878-9639-6827,
        """.trimIndent()
        val parsed = CsvCodec.parseCsv(sampleCsv).first()
        val existingWithLocalThumb = parsed.copy(
            id = "WRG-005",
            photoThumbnailBase64 = "base64_thumb_data"
        )

        assertTrue(existingWithLocalThumb.hasSameSheetFields(parsed))
        assertTrue(!existingWithLocalThumb.hasSameSheetFields(parsed.copy(noHp = "08123456")))

        val updateMap = parsed.toUpdateMap("admin@banjar.id", includeThumbnail = false)
        assertTrue(!updateMap.containsKey("photoThumbnailBase64"))
        assertEquals("0878-9639-6827", updateMap["noHp"])
    }

    @Test
    fun parseTableRows_handlesSheetsApiUnformattedValues() {
        val table = listOf(
            listOf("id", "nama_warga", "alamat", "latitude", "longitude", "status", "no_hp", "foto_warga"),
            listOf("WRG-001", "I Made Rumana", "Dauh Uma", "-8.528974", "115.316569", "Krama Banjar", "0811-1842-428", "")
        )
        val parsed = CsvCodec.parseTableRows(table)
        assertEquals(1, parsed.size)
        assertEquals("WRG-001", parsed.first().code)
        assertEquals(-8.528974, parsed.first().latitude, 0.000001)
        assertEquals("0811-1842-428", parsed.first().noHp)
    }

    @Test
    fun validateAppsScriptUrl_catchesEditorUrlAndAcceptsExecUrl() {
        val service = com.example.data.remote.GoogleWorkspaceService()
        val editErr = service.validateAppsScriptUrl("https://script.google.com/macros/s/abc123/edit")
        assertTrue(editErr != null)

        val valid = service.validateAppsScriptUrl("https://script.google.com/macros/s/AKfycbx1234567890/exec")
        assertEquals(null, valid)
    }
}
