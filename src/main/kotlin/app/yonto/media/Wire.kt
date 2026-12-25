package app.yonto.media

import app.yonto.content.ExternalIds
import app.yonto.content.VideoRange
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The app refuses a null where a field has a default, so a field with nothing to say is left out. */
@OptIn(ExperimentalSerializationApi::class)
val WireJson = Json { explicitNulls = false }

@Serializable
class CategoriesAnswer(val categories: List<WireCategory>)

@Serializable
class WireCategory(val id: String, val name: String)

@Serializable
class FiltersAnswer(val filters: List<WireFilter>)

@Serializable
class WireFilter(val id: String, val name: String, val options: List<WireOption>, val init: String? = null, val meaning: String? = null)

@Serializable
class WireOption(val id: String, val name: String, val meaning: String? = null)

@Serializable
class ListingAnswer(val items: List<WireTitle>, val page: Int, val hasMore: Boolean)

@Serializable
class SearchAnswer(val items: List<WireTitle>)

@Serializable
class WireTitle(
    val id: String,
    val title: String,
    val type: String,
    val year: String? = null,
    val ids: ExternalIds? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val rating: String? = null,
)

@Serializable
class WireDetail(
    val id: String,
    val title: String,
    val playbackOptions: List<WirePlayback>,
    val type: String,
    val year: String? = null,
    val ids: ExternalIds? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    val synopsis: String = "",
    val credits: WireCredits? = null,
)

@Serializable
class WireCredits(
    val cast: List<WirePerson> = emptyList(),
    val directors: List<WirePerson> = emptyList(),
    val writers: List<WirePerson> = emptyList(),
    val studios: List<String> = emptyList(),
)

@Serializable
class WirePerson(val name: String, val role: String? = null)

@Serializable
class WirePlayback(
    val label: String,
    val stream: WireStream,
    val season: Int? = null,
    val episode: Int? = null,
    val about: WireAbout? = null,
    val video: WirePicture? = null,
    val preview: WirePreview? = null,
)

/** What an episode is, for its row on the title's page. */
@Serializable
class WireAbout(
    val title: String? = null,
    val overview: String? = null,
    val still: String? = null,
    val runtime: Int? = null,
    val aired: String? = null,
)

/** The episode's own file, for the app to read a frame from where it has no still; [version] changes when it does. */
@Serializable
class WirePreview(val url: String, val mimeType: String, val version: String)

/** What a copy's picture is, as its name says it. */
@Serializable
class WirePicture(val height: Int? = null, val range: VideoRange? = null)

@Serializable
class WireStream(val url: String, val mimeType: String, val subtitles: List<WireSubtitle> = emptyList())

@Serializable
class WireSubtitle(
    val url: String,
    val label: String,
    val mimeType: String,
    val language: String? = null,
    val forced: Boolean = false,
    val default: Boolean = false,
)

@Serializable
class HealthAnswer(val status: String)

@Serializable
class ErrorAnswer(val error: String)
