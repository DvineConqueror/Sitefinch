package app.workphotolog.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TemplateTransferTest {
    @Test
    fun packPreservesLogoAndLayoutAndMergesWithoutReplacingSavedStyles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.filesDir, "stamp-logos").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val logo = File(directory, "$id.png")
        val document = File.createTempFile("template-test-", ".json", File(context.cacheDir, "share").apply { mkdirs() })
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", document)
        var installedLogo: File? = null
        try {
            val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.BLUE)
                logo.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val originalLogo = logo.readBytes()
            val style = StampTemplate(
                StampPreset.FIELD_NOTE, layout = StampLayout.LEDGER, logoId = id,
                organization = "Synthetic crew", worker = "Sample worker", address = "Test address",
                businessCardContact = "test@example.com", showBusinessCard = true,
                recordedAddress = defaultAddressParts.associateWith { "Synthetic GPS address" },
            )
            val transfer = TemplateTransfer(context)
            val data = transfer.prepare(mapOf("Field survey" to style), includeText = false)
            transfer.save(uri, data)
            val pack = transfer.read(uri)
            val imported = pack.templates.getValue("Field survey")
            assertEquals(StampLayout.LEDGER, imported.layout)
            assertTrue(imported.showBusinessCard)
            assertEquals("", imported.organization + imported.worker + imported.address + imported.businessCardContact)
            assertTrue(imported.recordedAddress.isEmpty())

            val existingLogo = byteArrayOf(1, 2, 3)
            logo.writeBytes(existingLogo)
            val incoming = transfer.install(pack)
            val newId = incoming.getValue("Field survey").logoId
            assertNotEquals(id, newId)
            installedLogo = File(directory, "$newId.png")
            assertArrayEquals(existingLogo, logo.readBytes())
            assertArrayEquals(originalLogo, installedLogo.readBytes())

            val library = mapOf("FIELD SURVEY" to style)
            val merged = mergeTemplatePack(library, incoming)
            assertEquals(style, merged["FIELD SURVEY"])
            assertEquals(incoming.getValue("Field survey"), merged["Field survey (2)"])
            assertEquals(merged, mergeTemplatePack(merged, transfer.install(pack)))

            logo.writeBytes(originalLogo)
            transfer.save(uri, transfer.prepare(mapOf("Field survey" to style), includeText = true))
            assertEquals(style.copy(recordedAddress = emptyMap()), transfer.read(uri).templates["Field survey"])

            val broken = JSONObject(data.toString(Charsets.UTF_8))
            broken.getJSONObject("logos").put(id, "AQID")
            document.writeText(broken.toString())
            assertTrue(runCatching { transfer.read(uri) }.isFailure)
            broken.put("version", 100)
            document.writeText(broken.toString())
            assertTrue(runCatching { transfer.read(uri) }.exceptionOrNull() is TemplateTransferException)
        } finally {
            logo.delete()
            installedLogo?.delete()
            document.delete()
        }
    }
}
