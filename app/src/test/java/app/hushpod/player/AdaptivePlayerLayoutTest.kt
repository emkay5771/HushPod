package app.hushpod.player

import app.hushpod.ui.dialog.bottomsheet.media.PlayerLayoutMode
import app.hushpod.ui.dialog.bottomsheet.media.resolvePlayerLayoutMode
import app.hushpod.ui.dialog.bottomsheet.media.resolveTwoPaneLeftWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptivePlayerLayoutTest {

    @Test
    fun `phone portrait uses PORTRAIT`() {
        assertEquals(
            PlayerLayoutMode.PORTRAIT,
            resolvePlayerLayoutMode(widthDp = 411f, heightDp = 914f, isTabletop = false, hasVerticalHinge = false)
        )
    }

    @Test
    fun `phone landscape uses COMPACT_LANDSCAPE`() {
        assertEquals(
            PlayerLayoutMode.COMPACT_LANDSCAPE,
            resolvePlayerLayoutMode(widthDp = 914f, heightDp = 411f, isTabletop = false, hasVerticalHinge = false)
        )
    }

    @Test
    fun `narrow split screen without hinge stays PORTRAIT`() {
        assertEquals(
            PlayerLayoutMode.PORTRAIT,
            resolvePlayerLayoutMode(widthDp = 620f, heightDp = 700f, isTabletop = false, hasVerticalHinge = false)
        )
    }

    @Test
    fun `foldable with vertical hinge at 600dp uses TWO_PANE`() {
        assertEquals(
            PlayerLayoutMode.TWO_PANE,
            resolvePlayerLayoutMode(widthDp = 600f, heightDp = 700f, isTabletop = false, hasVerticalHinge = true)
        )
    }

    @Test
    fun `unfolded foldable at 700dp uses TWO_PANE`() {
        assertEquals(
            PlayerLayoutMode.TWO_PANE,
            resolvePlayerLayoutMode(widthDp = 700f, heightDp = 841f, isTabletop = false, hasVerticalHinge = false)
        )
    }

    @Test
    fun `wide tablet uses TWO_PANE`() {
        assertEquals(
            PlayerLayoutMode.TWO_PANE,
            resolvePlayerLayoutMode(widthDp = 1280f, heightDp = 800f, isTabletop = false, hasVerticalHinge = false)
        )
    }

    @Test
    fun `tabletop posture with sufficient height uses TABLETOP`() {
        assertEquals(
            PlayerLayoutMode.TABLETOP,
            resolvePlayerLayoutMode(widthDp = 841f, heightDp = 700f, isTabletop = true, hasVerticalHinge = false)
        )
    }

    @Test
    fun `short multi-window height prefers COMPACT_LANDSCAPE over TWO_PANE`() {
        assertEquals(
            PlayerLayoutMode.COMPACT_LANDSCAPE,
            resolvePlayerLayoutMode(widthDp = 700f, heightDp = 420f, isTabletop = false, hasVerticalHinge = false)
        )
    }

    @Test
    fun `two-pane left weight balances hinge, medium foldable, and wide tablet`() {
        assertEquals(0.50f, resolveTwoPaneLeftWeight(widthDp = 700f, hasVerticalHinge = true), 0.001f)
        assertEquals(0.48f, resolveTwoPaneLeftWeight(widthDp = 700f, hasVerticalHinge = false), 0.001f)
        assertEquals(0.44f, resolveTwoPaneLeftWeight(widthDp = 1280f, hasVerticalHinge = false), 0.001f)
    }
}
