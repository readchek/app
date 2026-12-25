package page.chek.app.settings

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.RequestBody.Companion.toRequestBody
import page.chek.app.data.api.ChekClient
import kotlinx.serialization.serializer

/** How explicit a series is, mildest first, on the scale MangaDex uses. */
@Serializable
enum class ContentRating {
    @SerialName("safe") Safe,
    @SerialName("suggestive") Suggestive,
    @SerialName("erotica") Erotica,
    @SerialName("pornographic") Pornographic;

    val isMature: Boolean get() = this == Erotica || this == Pornographic
}

@Serializable
data class ContentRatings(val contentRatings: List<ContentRating>)

@Serializable
data class WebLink(val code: String)

suspend fun ChekClient.contentRatings(): Set<ContentRating> =
    get<ContentRatings>("api/v1/me/content-ratings").contentRatings.toSet()

suspend fun ChekClient.setContentRatings(ratings: Set<ContentRating>): Set<ContentRating> =
    put<ContentRatings, ContentRatings>(
        "api/v1/me/content-ratings",
        ContentRatings(ContentRating.entries.filter { it in ratings }),
    ).contentRatings.toSet()

/** A one-time code that signs the web app in as this account. */
suspend fun ChekClient.webLink(): String =
    send(request(url("api/v1/me/web-link")).post(ByteArray(0).toRequestBody()).build(), serializer<WebLink>()).code
