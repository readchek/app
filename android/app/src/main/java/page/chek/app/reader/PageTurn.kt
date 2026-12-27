package page.chek.app.reader

import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * How far [index] is through a turn: 0 when it's the page in view, between 0
 * and 1 while it's the one turning away, between -1 and 0 while it's the one
 * being uncovered underneath.
 */
private fun PagerState.turnOf(index: Int): Float = (currentPage - index) + currentPageOffsetFraction

/**
 * A page turn on a pager's pages. Slide leaves the pager as it is. Curl
 * keeps both pages still and folds the turning one over at a line that
 * follows the finger, showing the page's back with the art faintly through
 * it, the bend shaded and a shadow cast on the page underneath. The pager
 * still owns the drag, the fling and the settle, so a curl turns exactly as
 * far, and as reliably, as a slide does.
 *
 * Each page draws only its own part of the screen, the turning page up to
 * the fold and the one underneath past it, so it doesn't matter which the
 * pager draws on top.
 */
fun Modifier.pageTurn(pager: PagerState, index: Int, turn: ReaderSettings.PageTurn, reversed: Boolean, paper: Color): Modifier {
    if (turn == ReaderSettings.PageTurn.Slide) return this
    return this
        .graphicsLayer {
            val t = pager.turnOf(index)
            // Undoes the pager's slide: a curled page stays where it is.
            translationX = if (reversed) -t * size.width else t * size.width
            alpha = if (abs(t) >= 1f) 0f else 1f
        }
        .drawWithContent {
            val t = pager.turnOf(index)
            when {
                t == 0f || abs(t) >= 1f -> drawContent()
                t < 0f -> drawUnderneath(1f + t, reversed)
                else -> drawTurning(t, reversed, paper)
            }
        }
}

/** A softer settle for a curl, as a sheet of paper falls rather than snaps. */
@Composable
fun pageTurnFling(pager: PagerState, turn: ReaderSettings.PageTurn): TargetedFlingBehavior =
    if (turn == ReaderSettings.PageTurn.Curl) {
        PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = spring(dampingRatio = 1f, stiffness = 260f))
    } else {
        PagerDefaults.flingBehavior(state = pager)
    }

/**
 * Where the fold is a fraction [turned] of the way through: a line leaning
 * so the bottom corner leads, as a page lifted by its corner does. It starts
 * just past the edge the page turns from and ends just past the other.
 */
private class Fold(val width: Float, val height: Float, turned: Float, val reversed: Boolean) {
    private val lean = height * 0.22f
    private val bottomX = width - turned * (width + lean)
    private fun x(v: Float) = if (reversed) width - v else v

    /** The fold's ends, top then bottom, on screen. */
    val top = Offset(x(bottomX + lean), 0f)
    val bottom = Offset(x(bottomX), height)
    private val corners = listOf(Offset(x(width), 0f), Offset(x(width), height))

    /** A unit step across the fold, toward the page's free edge. */
    val across: Offset
    init {
        val dx = bottom.x - top.x
        val dy = bottom.y - top.y
        val length = kotlin.math.sqrt(dx * dx + dy * dy)
        var n = Offset(-dy / length, dx / length)
        // Toward the edge the page turns from. Not toward a corner, which early on can be short of a fold that leans past it.
        if ((n.x < 0f) != reversed) n = Offset(-n.x, -n.y)
        across = n
    }

    /** The fold's angle on screen, in degrees, for mirroring the page over it. */
    val degrees = Math.toDegrees(kotlin.math.atan2((bottom.y - top.y).toDouble(), (bottom.x - top.x).toDouble())).toFloat()

    /** How far the page reaches past the fold, which is how wide the flap is. */
    val reach = corners.maxOf { (it - top).dot(across) }

    private fun mirrored(p: Offset): Offset = p - across * (2f * (p - top).dot(across))

    /** The part of the page past the fold, which has lifted off. */
    val past = Path().apply { moveTo(top.x, top.y); lineTo(corners[0].x, 0f); lineTo(corners[1].x, height); lineTo(bottom.x, bottom.y); close() }

    /** The page short of the fold, still lying flat. */
    val short = Path().apply { moveTo(top.x, top.y); lineTo(x(0f), 0f); lineTo(x(0f), height); lineTo(bottom.x, bottom.y); close() }

    /** The lifted part laid over, back up. */
    val flap = Path().apply {
        val a = mirrored(corners[0])
        val b = mirrored(corners[1])
        moveTo(top.x, top.y); lineTo(a.x, a.y); lineTo(b.x, b.y); lineTo(bottom.x, bottom.y); close()
    }

    fun gradient(vararg stops: Pair<Float, Color>, from: Float, to: Float) = Brush.linearGradient(
        *stops,
        start = top + across * from,
        end = top + across * to,
    )
}

private fun Offset.dot(o: Offset) = x * o.x + y * o.y

/** The page being uncovered: only past the fold, with the flap's shadow along it. */
private fun ContentDrawScope.drawUnderneath(turned: Float, reversed: Boolean) {
    val fold = Fold(size.width, size.height, turned, reversed)
    clipPath(fold.past) {
        this@drawUnderneath.drawContent()
        // Deepest midway, when the flap stands highest off the page.
        val lift = sin(PI * turned).toFloat()
        val reach = size.width * 0.18f * lift + 1f
        drawRect(
            fold.gradient(
                0f to Color.Black.copy(alpha = 0.45f * lift),
                0.3f to Color.Black.copy(alpha = 0.18f * lift),
                1f to Color.Transparent,
                from = 0f, to = reach,
            ),
        )
    }
}

/** The page turning away: its front where it still lies flat, then its back laid over it. */
private fun ContentDrawScope.drawTurning(turned: Float, reversed: Boolean, paper: Color) {
    val fold = Fold(size.width, size.height, turned, reversed)
    val front = Path().apply { op(fold.short, fold.flap, PathOperation.Difference) }
    clipPath(front) {
        this@drawTurning.drawContent()
    }
    val flap = Path().apply { op(fold.flap, fold.short, PathOperation.Intersect) }
    clipPath(flap) {
        drawRect(paper)
        // The part past the fold, mirrored over it, as the back of the
        // sheet with the front's ink showing faintly through.
        withTransform({
            translate(fold.top.x, fold.top.y)
            rotate(fold.degrees, pivot = Offset.Zero)
            scale(1f, -1f, pivot = Offset.Zero)
            rotate(-fold.degrees, pivot = Offset.Zero)
            translate(-fold.top.x, -fold.top.y)
        }) {
            this@drawTurning.drawContent()
        }
        drawRect(paper.copy(alpha = 0.84f))
        // The bend: darker in the crease, a soft highlight where it rounds, then flat to the edge.
        drawRect(
            fold.gradient(
                0f to Color.Black.copy(alpha = 0.28f),
                0.06f to Color.Black.copy(alpha = 0.10f),
                0.2f to Color.White.copy(alpha = 0.22f),
                0.45f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.05f),
                from = 0f, to = -fold.reach,
            ),
        )
    }
}

/** The back of a page, a little toward the reader's background so it never glares on dark. */
fun pageBack(background: Color): Color = lerp(Color(0xFFF7F4EE), background, 0.18f)

/** A tap's turn, at the same pace as a let-go one. */
fun turnSpring(turn: ReaderSettings.PageTurn): androidx.compose.animation.core.AnimationSpec<Float> =
    if (turn == ReaderSettings.PageTurn.Curl) spring(dampingRatio = 1f, stiffness = 260f) else spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)
