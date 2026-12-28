package io.betterstremio.tv.core

/** An episode as Stremio's add-ons name it: `tt123:2:5`, or `kitsu:123:5` and `mal:123:5` without seasons. */
data class EpisodeId(val source: String, val id: String, val season: Int?, val episode: Int) {
    companion object {
        fun parse(videoId: String?): EpisodeId? {
            val parts = videoId.orEmpty().split(":")
            return when {
                parts.size == 3 && parts[0].startsWith("tt") -> EpisodeId("imdb", parts[0], parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
                parts.size == 3 && (parts[0] == "kitsu" || parts[0] == "mal") -> EpisodeId(parts[0], parts[1], null, parts[2].toIntOrNull() ?: return null)
                else -> null
            }?.takeIf { it.episode > 0 }
        }
    }
}

data class MalEpisode(val malId: String, val episode: Int)

/** Matches episodes to MyAnimeList's entries, with the list that scripts/anime-map.js makes. */
class AnimeMap(private val lines: () -> Sequence<String>) {
    private class Row(val imdb: String, val season: String, val offset: Int, val mal: String, val kitsu: String)

    private fun rows(matches: (Row) -> Boolean): List<Row> = lines().mapNotNull { line ->
        val f = line.split('\t')
        if (f.size == 5) Row(f[0], f[1], f[2].toIntOrNull() ?: 0, f[3], f[4]).takeIf(matches) else null
    }.toList()

    /** [episodes]: season and number of all the show's episodes, for shows that MyAnimeList numbers across seasons. */
    fun toMal(id: EpisodeId, episodes: List<Pair<Int, Int>>): MalEpisode? = when (id.source) {
        "mal" -> MalEpisode(id.id, id.episode)
        "kitsu" -> rows { it.kitsu == id.id }.firstOrNull()?.let { MalEpisode(it.mal, id.episode) }
        else -> {
            val rows = rows { it.imdb == id.id }
            fun pick(season: String, number: Int) = rows.filter { it.season == season && it.offset < number }.maxByOrNull { it.offset }?.let { MalEpisode(it.mal, number - it.offset) }
            pick(id.season.toString(), id.episode) ?: numberAcrossSeasons(id, episodes)?.let { pick("a", it) }
        }
    }

    /** The IMDb form of [id], for IntroDB. */
    fun toImdb(id: EpisodeId): EpisodeId? {
        if (id.source == "imdb") return id
        val row = rows { it.imdb.isNotEmpty() && (if (id.source == "mal") it.mal else it.kitsu) == id.id }.firstOrNull() ?: return null
        return EpisodeId("imdb", row.imdb, row.season.toIntOrNull() ?: return null, row.offset + id.episode)
    }

    private fun numberAcrossSeasons(id: EpisodeId, episodes: List<Pair<Int, Int>>): Int? {
        if ((id.season ?: 0) < 1) return null
        val index = episodes.filter { it.first > 0 }.distinct().sortedWith(compareBy({ it.first }, { it.second })).indexOf(id.season to id.episode)
        if (index < 0) return null
        return LEFT_OUT[id.id].orEmpty().fold(index + 1) { number, missing -> if (number >= missing) number + 1 else number }
    }

    private companion object {
        /** Episodes that Cinemeta doesn't list, which would shift all later ones: a One Piece crossover. */
        val LEFT_OUT = mapOf("tt0388629" to listOf(590))
    }
}
