package app.tremolo.bench

import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.model.RawWindow
import app.tremolo.shared.model.RawWindowCodec
import app.tremolo.shared.stats.ZoneHistory
import java.io.File
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** One recording as the phone stored it, with the analysis it had there. */
class Recording(
    val id: String,
    val trialId: String?,
    val kind: String,
    val startMillis: Long,
    val label: String?,
    val rating: Int?,
    val jerky: Boolean?,
    val stored: WindowFeatures?,
    private val file: File,
) {
    val hasRaw: Boolean get() = file.isFile

    fun raw(): RawWindow? = runCatching { file.inputStream().use { RawWindowCodec.read(it) } }.getOrNull()
}

class TrialInfo(val id: String, val label: String, val startMillis: Long, val endMillis: Long)

class Rating(val epochDay: Long, val tremor: Int)

/** The export made by tools/export_windows.py, next to the folder with the raw files. */
class Dataset(dir: File) {
    private val json = Json { ignoreUnknownKeys = true }

    val recordings: List<Recording> = File(dir, "windows.jsonl").readLines().filter { it.isNotBlank() }.map { line ->
        val o = json.parseToJsonElement(line).jsonObject
        Recording(
            id = o.text("windowId")!!,
            trialId = o.text("trialId"),
            kind = o.text("kind")!!,
            startMillis = o["startMillis"]!!.jsonPrimitive.long,
            label = o.text("label"),
            rating = o.text("labelRating")?.toIntOrNull(),
            jerky = o.text("labelJerky")?.let { it == "1" || it == "true" },
            stored = (o["features"] as? JsonObject)?.let { json.decodeFromJsonElement(WindowFeatures.serializer(), it) },
            file = File(File(dir, "raw"), o.text("file")!!),
        )
    }

    val trials: List<TrialInfo> = array(File(dir, "trials.json")).map {
        val o = it.jsonObject
        TrialInfo(o.text("id")!!, o.text("label").orEmpty(), o["startMillis"]!!.jsonPrimitive.long, o["endMillis"]!!.jsonPrimitive.long)
    }

    val ratings: List<Rating> = array(File(dir, "ratings.json")).map {
        val o = it.jsonObject
        Rating(o["epochDay"]!!.jsonPrimitive.long, o.text("tremor")!!.toInt())
    }

    /** Where the wearer was and when; this computer's zone when the export does not say. */
    val zones: ZoneHistory = File(dir, "zones.txt").takeIf { it.isFile }?.let { ZoneHistory.decode(it.readText()) }
        ?: ZoneHistory.of(ZoneId.systemDefault())

    private fun array(file: File): JsonArray = json.parseToJsonElement(file.readText()) as JsonArray

    private fun JsonObject.text(key: String): String? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
}
