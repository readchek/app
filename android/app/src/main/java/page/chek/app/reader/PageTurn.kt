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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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

/** The turn's x positions, measured from the edge the page turns from. */
private class Geometry(val width: Float, val reversed: Boolean) {
    fun x(v: Float) = if (reversed) width - v else v
    fun start(a: Float, b: Float) = min(x(a), x(b))
    fun end(a: Float, b: Float) = max(x(a), x(b))
}

/** The page being uncovered: only past the fold, with the flap's shadow along it. */
private fun ContentDrawScope.drawUnderneath(turned: Float, reversed: Boolean) {
    val g = Geometry(size.width, reversed)
    val fold = size.width * (1f - turned)
    clipRect(left = g.start(fold, size.width), right = g.end(fold, size.width)) {
        this@drawUnderneath.drawContent()
        // Deepest midway, when the flap stands highest off the page.
        val lift = sin(PI * turned).toFloat()
        val reach = size.width * 0.16f * lift + 1f
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.42f * lift),
                0.35f to Color.Black.copy(alpha = 0.16f * lift),
                1f to Color.Transparent,
                startX = g.x(fold),
                endX = g.x(fold + reach),
            ),
        )
    }
}

/** The page turning away: its front up to the flap's edge, then its back up to the fold. */
private fun ContentDrawScope.drawTurning(turned: Float, reversed: Boolean, paper: Color) {
    val w = size.width
    val g = Geometry(w, reversed)
    val fold = w * (1f - turned)
    val edge = 2f * fold - w
    val lift = sin(PI * turned).toFloat()
    if (edge > 0f) {
        clipRect(left = g.start(0f, edge), right = g.end(0f, edge)) {
            this@drawTurning.drawContent()
            // The flap's own shadow, falling on the front just past its edge.
            val reach = w * 0.05f * lift + 1f
            drawRect(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.22f * lift),
                    1f to Color.Transparent,
                    startX = g.x(edge),
                    endX = g.x(edge - reach),
                ),
            )
        }
    }
    val flapStart = max(edge, 0f)
    clipRect(left = g.start(flapStart, fold), right = g.end(flapStart, fold)) {
        drawRect(paper)
        // The part past the fold, mirrored onto the flap, as the back of the
        // sheet with the front's ink showing faintly through.
        scale(scaleX = -1f, scaleY = 1f, pivot = Offset(g.x(fold), size.height / 2f)) {
            this@drawTurning.drawContent()
        }
        drawRect(paper.copy(alpha = 0.84f))
        // The bend: darker in the crease, a soft highlight where it rounds, then flat to the edge.
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.26f),
                0.08f to Color.Black.copy(alpha = 0.10f),
                0.22f to Color.White.copy(alpha = 0.18f),
                0.45f to Color.Transparent,
                0.92f to Color.Black.copy(alpha = 0.04f),
                1f to Color.Black.copy(alpha = 0.10f),
                startX = g.x(fold),
                endX = g.x(edge),
            ),
        )
    }
}

/** The back of a page, a little toward the reader's background so it never glares on dark. */
fun pageBack(background: Color): Color = lerp(Color(0xFFF7F4EE), background, 0.18f)

/** A tap's turn, at the same pace as a let-go one. */
fun turnSpring(turn: ReaderSettings.PageTurn): androidx.compose.animation.core.AnimationSpec<Float> =
    if (turn == ReaderSettings.PageTurn.Curl) spring(dampingRatio = 1f, stiffness = 260f) else spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)
