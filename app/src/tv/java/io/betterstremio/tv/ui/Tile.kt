package io.betterstremio.tv.ui

import com.stremio.core.types.library.LibraryItem
import com.stremio.core.types.resource.MetaItemPreview
import com.stremio.core.types.resource.PosterShape
import io.betterstremio.tv.core.RowShape

/** One title as the cards and the hero show it, from a catalog, the library or Cinemeta. */
data class Tile(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val background: String?,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val runtime: String? = null,
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val shape: RowShape = RowShape.POSTER,
    /** Watched share of the last video, 0..1, or null. */
    val progress: Float? = null,
    val watched: Boolean = false,
    /** New episodes since last watched. */
    val newVideos: Int = 0,
    /** The video to resume (series episode id). */
    val videoId: String? = null,
    val preview: MetaItemPreview? = null,
    /** The title's IMDb id, for artwork, also when the add-on uses other ids. */
    val imdbId: String? = id.takeIf { it.startsWith("tt") },
)

/** Add-ons with other ids often still use artwork addresses that hold the IMDb id. */
private val IMDB_ID = Regex("""\btt\d{7,}\b""")

const val METAHUB = "https://images.metahub.space"

fun metahubBackground(id: String) = if (id.startsWith("tt")) "$METAHUB/background/medium/$id/img" else null
fun metahubPoster(id: String) = if (id.startsWith("tt")) "$METAHUB/poster/medium/$id/img" else null
fun metahubLogo(id: String) = if (id.startsWith("tt")) "$METAHUB/logo/medium/$id/img" else null

fun PosterShape?.toRowShape() = when (this) {
    is PosterShape.LANDSCAPE -> RowShape.LANDSCAPE
    is PosterShape.SQUARE -> RowShape.SQUARE
    else -> RowShape.POSTER
}

fun MetaItemPreview.toTile(): Tile {
    val links = links
    return Tile(
        id = id,
        type = type,
        name = name,
        poster = poster?.takeIf { it.isNotBlank() } ?: metahubPoster(id),
        background = background?.takeIf { it.isNotBlank() } ?: metahubBackground(id),
        logo = logo?.takeIf { it.isNotBlank() },
        description = description?.takeIf { it.isNotBlank() },
        releaseInfo = releaseInfo?.takeIf { it.isNotBlank() },
        runtime = runtime?.takeIf { it.isNotBlank() },
        rating = links.firstOrNull { it.category == "imdb" }?.name,
        genres = links.filter { it.category == "Genres" }.map { it.name },
        cast = links.filter { it.category == "Cast" }.map { it.name },
        shape = posterShape.toRowShape(),
        watched = watched,
        preview = this,
        imdbId = id.takeIf { it.startsWith("tt") } ?: listOf(logo, background, poster).firstNotNullOfOrNull { IMDB_ID.find(it.orEmpty())?.value },
    )
}

fun LibraryItem.toTile(): Tile = Tile(
    id = id,
    type = type,
    name = name,
    poster = poster?.takeIf { it.isNotBlank() } ?: metahubPoster(id),
    background = metahubBackground(id),
    shape = posterShape.toRowShape(),
    progress = (progress.toFloat() / 100f).takeIf { it > 0f && it < 1f },
    watched = watched,
    newVideos = notifications.toInt(),
    videoId = state.videoId?.takeIf { it.isNotBlank() },
)
