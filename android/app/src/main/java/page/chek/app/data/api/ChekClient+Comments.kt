package page.chek.app.data.api

import kotlinx.serialization.Serializable
import java.time.Instant

// Comments are read-only. They come from the site an extension reads, only
// when the server's admin turned them on, and nothing here posts or votes.

/** The order a site lists comments in. `top` is the site's own ranking. */
enum class CommentOrder(val query: String) {
    Top("top"), Newest("newest"), Oldest("oldest");

    companion object {
        fun of(text: String): CommentOrder? = entries.firstOrNull { it.query == text }
    }
}

/** How many comments a chapter has, and where its thread is. */
@Serializable
data class CommentSummary(val count: Int, /** Always HTTPS. */ val url: String? = null)

/** A stretch of a comment's text in one style. Styles that are off are left out. */
@Serializable
data class CommentRun(
    val text: String,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val strike: Boolean? = null,
    val code: Boolean? = null,
    val spoiler: Boolean? = null,
    val quote: Boolean? = null,
    /** Always HTTPS. */
    val link: String? = null,
)

@Serializable
data class CommentAuthor(val name: String, val avatarUrl: String? = null, val badge: String? = null)

/** A comment as the site shows it, its text as styled runs rather than HTML. */
@Serializable
data class Comment(
    val id: String,
    val author: CommentAuthor,
    val published: String? = null,
    val edited: Boolean = false,
    val body: List<CommentRun> = emptyList(),
    /** Paths on the server for attached pictures; resolve with [sourceImageUrl]. */
    val images: List<String> = emptyList(),
    /** The whole comment is a spoiler. */
    val spoiler: Boolean = false,
    val score: Int? = null,
    /** For a reply to a reply, who it answers. */
    val replyTo: String? = null,
    val replyCount: Int = 0,
    val url: String? = null,
) {
    val publishedAt: Instant? get() = sourceDate(published)
}

@Serializable
data class CommentPage(val items: List<Comment>, /** Null on the last page. */ val next: String? = null, val total: Int? = null)

/** The orders an extension's comments come in, its site's default first, or null without comments. */
val InstalledExtension.commentOrders: List<CommentOrder>? get() = comments?.mapNotNull { CommentOrder.of(it) }

/** How many comments a chapter has on its site, or null when it has no thread here. */
suspend fun ChekClient.commentSummary(source: String, chapterId: String): CommentSummary? = try {
    get("api/v1/me/extensions/$source/comments/summary", mapOf("chapterId" to chapterId))
} catch (e: ChekError.NotFound) {
    null
}

/** A page of a chapter's comments in one of the site's orders; pass [CommentPage.next] as [cursor]. */
suspend fun ChekClient.comments(source: String, chapterId: String, order: CommentOrder? = null, cursor: String? = null): CommentPage =
    get(
        "api/v1/me/extensions/$source/comments",
        mapOf("chapterId" to chapterId, "order" to order?.query, "cursor" to cursor),
    )

/** A page of the replies to one comment. */
suspend fun ChekClient.commentReplies(source: String, chapterId: String, commentId: String, cursor: String? = null): CommentPage =
    get(
        "api/v1/me/extensions/$source/comments/replies",
        mapOf("chapterId" to chapterId, "commentId" to commentId, "cursor" to cursor),
    )
