package app.workphotolog.android

import androidx.compose.runtime.Composable
import org.json.JSONArray
import org.json.JSONObject

internal data class GalleryStamp(val template: StampTemplate, val includeLocation: Boolean, val note: String? = null, val editedTime: Long? = null) {
    fun toJson() = JSONObject().put("template", template.toJson()).put("location", includeLocation).put("note", note).put("editedTime", editedTime)

    companion object {
        fun read(json: JSONObject) = GalleryStamp(
            StampTemplate.fromJson(json.getString("template")), json.optBoolean("location"),
            json.optString("note").takeIf { json.has("note") },
            if (json.isNull("editedTime")) null else json.getLong("editedTime"),
        )
    }
}

internal data class GalleryCopy(val id: String, val stamp: GalleryStamp) {
    val label get() = if (stamp.template.preset == null) "Original copy" else "Stamped copy"
}

internal data class GalleryEdits(val current: GalleryStamp, val copies: List<GalleryCopy>) {
    fun encode(): String = JSONObject().put("current", current.toJson()).put("copies", JSONArray().apply {
        copies.forEach { put(it.stamp.toJson().put("id", it.id)) }
    }).toString()

    companion object {
        fun decode(value: String): GalleryEdits {
            val root = JSONObject(value)
            val copies = root.getJSONArray("copies")
            return GalleryEdits(GalleryStamp.read(root.getJSONObject("current")), List(copies.length()) {
                val copy = copies.getJSONObject(it)
                GalleryCopy(copy.getString("id"), GalleryStamp.read(copy))
            })
        }
    }
}

internal fun Photo.captureStamp() = GalleryStamp(StampTemplate.fromJson(stampJson), includeLocation = true)

internal data class GalleryEntry(val photo: Photo, val copy: GalleryCopy? = null) {
    val id get() = copy?.id ?: photo.id
    fun stamp(edits: GalleryEdits?) = copy?.stamp ?: edits?.current ?: photo.captureStamp()
}

internal fun List<Photo>.withGalleryCopies(edits: Map<String, GalleryEdits>) = flatMap { photo ->
    listOf(GalleryEntry(photo)) + edits[photo.id]?.copies.orEmpty().map { GalleryEntry(photo, it) }
}

@Composable
internal fun galleryStampDetails(photo: Photo, project: String, stamp: GalleryStamp): StampDetails? {
    val template = stamp.template
    if (template.preset == null) return null
    val location = photo.location.takeIf { stamp.includeLocation }
    val logo = rememberStampLogo(template.logoId.takeIf { template.showLogo })
    val map = rememberStampMap(template.showMap, location, template.mapZoom, template.onlineMap)
    return stampDetails(project, stamp.note ?: photo.note, stamp.editedTime ?: photo.takenAtMillis, photo.utcOffsetMinutes, location, template,
        photoCode = photo.id.takeIf { template.showPhotoCode }, logo = logo, headingDegrees = photo.headingDegrees, map = map, editedTime = stamp.editedTime != null)
}
