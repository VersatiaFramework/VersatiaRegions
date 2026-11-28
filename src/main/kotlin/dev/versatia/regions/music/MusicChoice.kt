package dev.versatia.regions.music

/**
 * Which tracks the music of a column names: walking its regions from the innermost layer out, the first that names any
 * for the time of day decides, by `music-day` or `music-night`, or by `music` when it sets neither of those two. A
 * value is a list of track names or one text, split at commas; an empty one is silence.
 */
internal object MusicChoice {
    const val DAY = "music-day"
    const val NIGHT = "music-night"
    const val ANY = "music"

    /** The keys a region's music is in. */
    val KEYS = listOf(DAY, NIGHT, ANY)

    /** The tracks of a column whose regions hold [values], the outermost layer first. */
    fun tracks(values: List<Map<String, Any>>, night: Boolean): List<String> {
        for (region in values.asReversed()) {
            region[if (night) NIGHT else DAY]?.let { return names(it) }
            if (DAY !in region && NIGHT !in region) region[ANY]?.let { return names(it) }
        }
        return emptyList()
    }

    /** The track names of a value. */
    fun names(value: Any): List<String> = when (value) {
        is List<*> -> value.filterNotNull().flatMap { names(it) }
        else -> value.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
}
