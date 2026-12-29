package app.hushpod.ui.theme

import app.hushpod.AppColorPalette
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLookTest {
    private val gold = LookColor.Palette(AppColorPalette.GOLD)
    private val rose = LookColor.Palette(AppColorPalette.ROSE)
    private val goldForest = AppLook(gold, dark = AppDarkThemeStyle.FOREST)
    private val roseMist = AppLook(rose, AppPaletteStyle.VIBRANT, AppLightThemeStyle.MIST, AppDarkThemeStyle.DIM)

    @Test
    fun `the ready-made themes all differ`() {
        assertEquals(BuiltInTheme.entries.size, BuiltInTheme.entries.map { it.look }.toSet().size)
    }

    @Test
    fun `a look that matches no theme shows as Custom`() {
        val state = LookState(goldForest)
        assertTrue(state.isCustom)
        assertEquals(goldForest, state.mix?.look)
        assertNull(state.builtIn)
        assertNull(state.savedTheme)
    }

    @Test
    fun `a leftover style doesn't stop wallpaper colors from being the Wallpaper theme`() {
        val state = LookState().pick(AppLook(LookColor.Wallpaper, AppPaletteStyle.VIBRANT))
        assertEquals(BuiltInTheme.WALLPAPER, state.builtIn)
    }

    @Test
    fun `picking a theme keeps the mix on the Custom tile`() {
        val mixed = LookState(AppLook(LookColor.Icon)).pick(goldForest)
        val onTheme = mixed.pick(BuiltInTheme.PINE.look)
        assertEquals(BuiltInTheme.PINE, onTheme.builtIn)
        assertEquals(goldForest, onTheme.mix?.look)
        assertEquals(mixed.look, onTheme.pick(goldForest).look)
    }

    @Test
    fun `a look from before the themes is kept on the Custom tile too`() {
        assertEquals(goldForest, LookState(goldForest).pick(BuiltInTheme.ICON.look).mix?.look)
    }

    @Test
    fun `there is no mix until one is made`() {
        assertNull(LookState(AppLook(LookColor.Icon)).pick(BuiltInTheme.WALLPAPER.look).mix)
    }

    @Test
    fun `saving a mix makes it a theme`() {
        val state = LookState().pick(goldForest).save("a", "Woods")!!
        assertEquals("Woods", state.savedTheme?.name)
        assertEquals(goldForest, state.savedTheme?.look)
        assertFalse(state.isCustom)
        assertNull(state.mix)
    }

    @Test
    fun `changing a saved theme can update it`() {
        val edited = LookState().pick(goldForest).save("a", "Woods")!!.pick(roseMist)
        assertTrue(edited.isCustom)
        assertEquals("a", edited.edited?.id)
        assertEquals("still editing after the next change", "a", edited.pick(roseMist.copy(color = gold)).edited?.id)

        val updated = edited.update()!!
        assertEquals(listOf(SavedTheme("a", "Woods", roseMist)), updated.savedThemes)
        assertEquals("a", updated.savedTheme?.id)
    }

    @Test
    fun `changing a saved theme can become a new one`() {
        val state = LookState().pick(goldForest).save("a", "Woods")!!.pick(roseMist).save("b", "Pink fog")!!
        assertEquals(listOf(goldForest, roseMist), state.savedThemes.map { it.look })
        assertEquals("b", state.savedTheme?.id)
    }

    @Test
    fun `coming back to an edited mix still knows its theme`() {
        val edited = LookState().pick(goldForest).save("a", "Woods")!!.pick(roseMist)
        assertEquals("a", edited.pick(BuiltInTheme.PINE.look).pick(roseMist).edited?.id)
    }

    @Test
    fun `changing a ready-made theme starts a mix that belongs to no theme`() {
        val state = LookState(BuiltInTheme.PINE.look, listOf(SavedTheme("a", "Woods", goldForest))).pick(roseMist)
        assertNull(state.edited)
        assertNull(state.update())
    }

    @Test
    fun `rename changes only the name`() {
        val state = LookState(themes = listOf(SavedTheme("a", "Woods", goldForest), SavedTheme("b", "Fog", roseMist)))
        assertEquals(
            listOf(SavedTheme("a", "Forest", goldForest), SavedTheme("b", "Fog", roseMist)),
            state.rename("a", "Forest")!!.savedThemes
        )
    }

    @Test
    fun `deleting the theme in use keeps the look, and undo puts it back in place`() {
        val themes = listOf(SavedTheme("a", "Woods", goldForest), SavedTheme("b", "Fog", roseMist))
        val before = LookState(goldForest, themes)
        val deleted = before.delete("a")!!
        assertEquals(goldForest, deleted.look)
        assertTrue(deleted.isCustom)
        assertNull(deleted.edited)

        val undone = deleted.undoDelete("a", before)!!
        assertEquals(themes, undone.savedThemes)
        assertEquals("a", undone.savedTheme?.id)
        assertNull(undone.mix)
        assertNull("only once", undone.undoDelete("a", before))
    }

    @Test
    fun `undo doesn't touch a look picked in the meantime`() {
        val before = LookState(goldForest, listOf(SavedTheme("a", "Woods", goldForest)))
        val undone = before.delete("a")!!.pick(roseMist).undoDelete("a", before)!!
        assertEquals(roseMist, undone.look)
        assertEquals(roseMist, undone.mix?.look)
        assertEquals(1, undone.savedThemes.size)
    }

    // --- Saved list ---

    @Test
    fun `themes survive saving and reading`() {
        val looks = listOf(
            AppLook(LookColor.Wallpaper), AppLook(LookColor.Icon), roseMist, goldForest,
            AppLook(LookColor.Custom(0xFF123456), light = AppLightThemeStyle.SAGE)
        )
        val themes = looks.mapIndexed { i, look -> SavedTheme("$i", "Theme $i", look) }
        val read = SavedThemes.parse(SavedThemes.encode(themes))
        assertEquals(themes, read)
        assertEquals(looks, read?.map { it.look })
    }

    @Test
    fun `missing, extra and unknown values are read with defaults`() {
        val read = SavedThemes.parse(
            """[{"id":"a","name":"Old"},{"id":"b","name":"New","color":"PLAID","dark":"NEBULA","light":"PAPER","font":"Serif"}]"""
        )!!
        assertEquals(AppLook(LookColor.Icon), read[0].look)
        assertEquals(AppLook(LookColor.Icon, light = AppLightThemeStyle.PAPER), read[1].look)
        assertEquals("a newer version's color isn't lost when the list is saved here", "PLAID", read[1].color)
    }

    @Test
    fun `an unreadable list is told apart from an empty one`() {
        assertEquals(emptyList<SavedTheme>(), SavedThemes.parse(null))
        assertEquals(emptyList<SavedTheme>(), SavedThemes.parse(""))
        assertNull(SavedThemes.parse("not a list"))
    }

    @Test
    fun `with an unreadable list the look can change but themes can't`() {
        val state = LookState(goldForest, themes = null)
        assertEquals(roseMist, state.pick(roseMist).look)
        assertNull(state.save("a", "Woods"))
        assertNull(state.rename("a", "Woods"))
        assertNull(state.delete("a"))
        assertNull(state.pick(roseMist).themes)
    }

    // --- Names ---

    @Test
    fun `names are compared without case or outer spaces`() {
        assertTrue(SavedThemes.isNameTaken(" pine ", listOf("Pine")))
        assertFalse(SavedThemes.isNameTaken("Pine 2", listOf("Pine")))
    }

    @Test
    fun `a taken name gets a number and always fits`() {
        assertEquals("Gold", SavedThemes.freeName("Gold", listOf("Rose")))
        assertEquals("Gold 3", SavedThemes.freeName("Gold", listOf("gold", "Gold 2")))
        val long = "A very long color and background"
        val first = SavedThemes.freeName(long, emptyList())
        val second = SavedThemes.freeName(long, listOf(first))
        assertNotEquals(first, second)
        assertTrue(first.length <= SavedThemes.MAX_NAME_LENGTH && second.length <= SavedThemes.MAX_NAME_LENGTH)
    }
}
