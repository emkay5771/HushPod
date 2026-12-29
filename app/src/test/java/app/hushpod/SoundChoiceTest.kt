package app.hushpod

import androidx.datastore.preferences.core.mutablePreferencesOf
import app.hushpod.automute.dsp.BleepStyle
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.WavDecoder
import app.hushpod.ui.hushcast.SoundUse
import app.hushpod.ui.hushcast.soundSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundChoiceTest {
    private val soft = SoundChoice.Tone(BleepStyle.SOFT)
    private val whoosh = SoundChoice.Skip(SkipSound.WHOOSH)
    private val quack = SoundChoice.Pack(PackSound.QUACK)
    private val own = SoundChoice.Own("content://bell")
    private val saved = listOf(CustomSoundPreset("1", "Bell", own.uri))

    private fun locked(use: SoundUse, inUse: SoundChoice, offered: Boolean = true, plus: Boolean = false) =
        soundSections(use, saved, offered, plus).flatten().filter { isPlusSound(it, inUse, offered, plus) }

    @Test
    fun `without Plus only the pack is locked, not added sounds or the free ones`() {
        assertEquals(PackSound.entries.map { SoundChoice.Pack(it) }, locked(SoundUse.WORDS, soft))
        assertEquals(PackSound.entries.map { SoundChoice.Pack(it) }, locked(SoundUse.ADS, whoosh))
    }

    @Test
    fun `the sound in use stays open after a plan ends`() {
        assertFalse(quack in locked(SoundUse.WORDS, quack))
        assertEquals(PackSound.entries.size - 1, locked(SoundUse.WORDS, quack).size)
    }

    @Test
    fun `nothing is locked with Plus, or where Plus isn't offered`() {
        assertTrue(locked(SoundUse.WORDS, soft, plus = true).isEmpty())
        assertTrue(locked(SoundUse.WORDS, soft, offered = false).isEmpty())
    }

    @Test
    fun `added sounds are above the divider without Plus and last with it`() {
        val free = BleepStyle.entries.map { SoundChoice.Tone(it) }
        val pack = PackSound.entries.map { SoundChoice.Pack(it) }
        assertEquals(listOf(free + own, pack), soundSections(SoundUse.WORDS, saved, plusOffered = true, hasPlus = false))
        assertEquals(listOf(free, pack + own), soundSections(SoundUse.WORDS, saved, plusOffered = true, hasPlus = true))
        assertEquals(listOf(free + pack + own), soundSections(SoundUse.WORDS, saved, plusOffered = false, hasPlus = false))
    }

    @Test
    fun `every choice is saved and read back, for words and for ads`() {
        val prefs = mutablePreferencesOf()
        for (choice in listOf(quack, own, SoundChoice.Tone(BleepStyle.WARM), quack, soft)) {
            prefs.putWordSound(choice)
            assertEquals(choice, prefs.wordSound())
            assertEquals(choice.muteMode.name, prefs[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE])
        }
        for (choice in listOf(quack, own, SoundChoice.Skip(SkipSound.TWO_NOTE), quack, whoosh)) {
            prefs.putAdSound(choice)
            assertEquals(choice, prefs.adSound())
        }
        assertEquals("the word sound is separate", soft, prefs.wordSound())
    }

    @Test
    fun `a Plus sound is never saved as one of the person's own`() {
        val prefs = mutablePreferencesOf()
        prefs.putWordSound(quack)
        prefs.putAdSound(quack)
        assertNull(prefs[SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI])
        assertNull(prefs[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI])
    }

    @Test
    fun `a sound this version doesn't have falls back to the free one`() {
        assertNull(PackSound.fromId("kazoo"))
        assertNull(PackSound.fromId(null))
        val prefs = mutablePreferencesOf(
            SettingsKeys.HUSHCAST_MUTE_ACTION_MODE to MuteActionMode.CUSTOM_SOUND.name,
            SettingsKeys.HUSHCAST_BLEEP_STYLE to BleepStyle.WARM.name,
            SettingsKeys.HUSHCAST_MUTE_PACK_SOUND to "kazoo",
            SettingsKeys.HUSHCAST_SKIP_PACK_SOUND to "kazoo",
            SettingsKeys.HUSHCAST_SKIP_SOUND to "AIRHORN"
        )
        assertEquals(SoundChoice.Tone(BleepStyle.WARM), prefs.wordSound())
        assertEquals(whoosh, prefs.adSound())
    }

    @Test
    fun `turning Sound off and on again keeps the Plus sound`() {
        val prefs = mutablePreferencesOf()
        prefs.putWordSound(quack)
        prefs[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE] = MuteActionMode.HARD_SILENCE.name
        assertEquals(quack, prefs.wordSound())
    }

    @Test
    fun `the saved names never change, and every one has a sound that can be read`() {
        assertEquals(
            listOf("quack", "drop", "glass", "pluck", "drum", "dial", "static", "chord"),
            PackSound.entries.map { it.id }
        )
        for (sound in PackSound.entries) {
            val file = WavDecoder.decode(File("src/main/res/raw/sound_${sound.id}.wav").readBytes())
            assertNotNull(sound.id, file)
            val seconds = file!!.samples.size.toFloat() / file.sampleRateHz
            assertTrue("${sound.id} is $seconds s", seconds in 0.2f..1f)
            // Quiet at both ends, so repeating it doesn't click.
            assertTrue(sound.id, maxOf(kotlin.math.abs(file.samples.first()), kotlin.math.abs(file.samples.last())) < 0.01f)
        }
    }
}
