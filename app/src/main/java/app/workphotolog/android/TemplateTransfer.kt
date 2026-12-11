package app.workphotolog.android

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val FORMAT = "sitefinch-templates"
private const val VERSION = 1
private const val MAX_TEMPLATES = 128
private const val MAX_FILE_BYTES = 16 * 1024 * 1024
private const val MAX_LOGO_BYTES = 2 * 1024 * 1024

internal class TemplateTransferException(message: String) : IOException(message)

internal class TemplatePack(
    val templates: Map<String, StampTemplate>,
    val logos: Map<String, ByteArray>,
)

internal class TemplateTransfer(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.filesDir, "stamp-logos")

    suspend fun read(uri: Uri): TemplatePack = withContext(Dispatchers.IO) {
        val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBounded(MAX_FILE_BYTES) }
            ?: throw TemplateTransferException("Couldn't open this file. Choose it again from Files.")
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        checkJsonNesting(text)
        val json = JSONObject(text)
        if (json.optString("format") != FORMAT) {
            throw TemplateTransferException("Choose a template file exported by Sitefinch.")
        }
        if (json.opt("version") != VERSION) {
            throw TemplateTransferException("This template file needs a different version of Sitefinch.")
        }
        val entries = json.getJSONArray("templates")
        require(entries.length() in 1..MAX_TEMPLATES)
        val names = mutableSetOf<String>()
        val templates = buildMap {
            repeat(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                val name = entry.getString("name").trim()
                require(name.length in 1..48 && names.add(name))
                val data = entry.getJSONObject("style")
                val template = StampTemplate.fromJson(data.toString()).copy(recordedAddress = emptyMap())
                require(template.preset != null && (data.isNull("logoId") || template.logoId != null))
                put(name, template)
            }
        }
        val source = json.getJSONObject("logos")
        val expected = templates.values.mapNotNull { it.logoId?.takeIf(::validStampLogoId) }.toSet()
        require(expected == source.keys().asSequence().toSet())
        val logos = expected.associateWith { id ->
            val encoded = source.getString(id)
            require(encoded.length <= ((MAX_LOGO_BYTES + 2) / 3) * 4)
            Base64.decode(encoded, Base64.NO_WRAP).also(::validateLogo)
        }
        TemplatePack(templates, logos)
    }

    suspend fun prepare(templates: Map<String, StampTemplate>, includeText: Boolean): ByteArray =
        withContext(Dispatchers.IO) {
            if (templates.size !in 1..MAX_TEMPLATES) throw tooLarge()
            val entries = JSONArray()
            val logos = JSONObject()
            var logoBytes = 0L
            for ((name, saved) in templates) {
                val style = if (includeText) saved else saved.withoutJobText()
                style.logoId?.takeIf(::validStampLogoId)?.let { id ->
                    if (!logos.has(id)) {
                        val bytes = try {
                            File(directory, "$id.png").inputStream().use { it.readBounded(MAX_LOGO_BYTES) }
                        } catch (tooLarge: TemplateTransferException) {
                            throw tooLarge
                        } catch (_: IOException) {
                            throw TemplateTransferException("The logo for “$name” is missing. Update the saved template and try again.")
                        }
                        logoBytes += bytes.size
                        if (bytes.size > MAX_LOGO_BYTES || logoBytes > MAX_FILE_BYTES * 3L / 4) throw tooLarge()
                        validateLogo(bytes)
                        logos.put(id, Base64.encodeToString(bytes, Base64.NO_WRAP))
                    }
                }
                entries.put(JSONObject().put("name", name).put(
                    "style", JSONObject(style.copy(recordedAddress = emptyMap()).toJson()),
                ))
            }
            val bytes = JSONObject().put("format", FORMAT).put("version", VERSION)
                .put("templates", entries).put("logos", logos).toString().toByteArray()
            if (bytes.size > MAX_FILE_BYTES) throw tooLarge()
            bytes
        }

    suspend fun save(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val destination = app.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Couldn't open destination")
        destination.use { it.write(bytes) }
    }

    suspend fun share(bytes: ByteArray): ShareRequest = withContext(Dispatchers.IO) {
        val folder = File(app.cacheDir, "share/templates").apply { mkdirs() }
        // Keep recent files for apps that read the attachment after the share sheet closes.
        val expiration = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        folder.listFiles()?.filter { it.lastModified() < expiration }?.forEach { it.delete() }
        val file = File.createTempFile("Sitefinch-templates-", ".json", folder)
        try {
            file.writeBytes(bytes)
        } catch (failure: IOException) {
            file.delete()
            throw failure
        }
        ShareRequest(file, "application/json")
    }

    suspend fun install(pack: TemplatePack): Map<String, StampTemplate> = withContext(Dispatchers.IO) {
        if (pack.logos.isNotEmpty() && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Couldn't create logo storage")
        }
        val installed = pack.logos.mapValues { (id, bytes) ->
            val incoming = File(directory, "$id.png")
            val target = if (incoming.exists() && !incoming.matches(bytes)) {
                val digest = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(bytes))
                File(directory, "${UUID(digest.long, digest.long)}.png")
            } else incoming
            if (target.exists()) {
                check(target.matches(bytes))
            } else {
                val file = AtomicFile(target)
                val output = file.startWrite()
                try {
                    output.write(bytes)
                    file.finishWrite(output)
                    check(target.matches(bytes))
                } catch (e: IOException) {
                    file.failWrite(output)
                    throw e
                }
            }
            target.nameWithoutExtension
        }
        pack.templates.mapValues { (_, style) -> style.copy(logoId = installed[style.logoId] ?: style.logoId) }
    }
}

internal fun mergeTemplatePack(
    current: Map<String, StampTemplate>,
    incoming: Map<String, StampTemplate>,
): Map<String, StampTemplate> {
    val merged = current.toMutableMap()
    val byName = current.entries.groupBy { it.key.lowercase() }
        .mapValues { (_, entries) -> entries.map { it.value }.toMutableList() }.toMutableMap()
    for ((name, template) in incoming) {
        var candidate = name
        var copy = 2
        while (true) {
            val key = candidate.lowercase()
            val matches = byName[key]
            if (matches == null) {
                merged[candidate] = template
                byName[key] = mutableListOf(template)
                break
            }
            if (template in matches) break
            val suffix = " (${copy++})"
            candidate = name.take(48 - suffix.length).dropLastWhile(Char::isHighSurrogate) + suffix
        }
    }
    return merged
}

private fun StampTemplate.withoutJobText() = copy(
    heading = "", organization = "", worker = "", site = "", employeeNumber = "", address = "",
    tags = "", businessCardName = "", businessCardRole = "", businessCardContact = "",
    styledNote = "", weather = "",
)

private fun File.matches(bytes: ByteArray): Boolean =
    length() == bytes.size.toLong() && readBytes().contentEquals(bytes)

private fun checkJsonNesting(text: String) {
    var depth = 0
    var quote: Char? = null
    var escaped = false
    for (character in text) {
        if (quote != null) {
            when {
                escaped -> escaped = false
                character == '\\' -> escaped = true
                character == quote -> quote = null
            }
        } else when (character) {
            '"' -> quote = character
            '\'', '/', '#' -> error("Unsupported template file syntax")
            '{', '[' -> require(++depth <= 16)
            '}', ']' -> require(--depth >= 0)
        }
    }
    require(depth == 0 && quote == null)
}

private fun InputStream.readBounded(limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) return result.toByteArray()
        if (count > limit - result.size()) throw tooLarge()
        result.write(buffer, 0, count)
    }
}

private fun validateLogo(bytes: ByteArray) {
    require(bytes.isNotEmpty() && bytes.size <= MAX_LOGO_BYTES)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outMimeType == "image/png" && options.outWidth in 1..640 && options.outHeight in 1..640)
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Invalid template logo")
    bitmap.recycle()
}

private fun tooLarge() = TemplateTransferException("Template files can hold up to 128 styles and 16 MiB. Try sharing fewer styles.")
