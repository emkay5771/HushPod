package app.hushpod.ui.scanner

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tactile feedback engine for Scanner:
 * 1. Synthesized dry mechanical detent tick (920Hz -> 340Hz triangle wave, 14ms, ZERO white-noise static)
 * 2. Synthesized warm station lock thud + analog harmonic (220Hz -> 88Hz sine thud + soft 520Hz+ harmonic, 60ms)
 * 3. Two-tier haptics (light detent tick vs. firm lock click)
 * 4. OS Reduce Motion (`ANIMATOR_DURATION_SCALE == 0f`) + user `tuneMotionEnabled` check.
 */
object ScannerFeedback {

    private const val SAMPLE_RATE = 44_100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val tickSamples: ShortArray by lazy { synthesizeInterStationTick() }

    @Volatile
    private var lastTickWallMs: Long = 0L

    fun fireDetentTick(context: Context, sfxEnabled: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastTickWallMs < 24L) return
        lastTickWallMs = now

        vibrateLightTick(context)
        if (sfxEnabled) {
            scope.launch { playStaticPcm(tickSamples, durationMs = 20L) }
        }
    }

    fun fireStationLock(context: Context, sfxEnabled: Boolean, channelIndex: Int = 0) {
        vibrateStationLock(context)
        if (sfxEnabled) {
            scope.launch {
                val samples = synthesizeStationLock(channelIndex.coerceIn(0, 12))
                playStaticPcm(samples, durationMs = 70L)
            }
        }
    }

    /**
     * Dry mechanical detent micro-click (920Hz -> 340Hz over 11ms triangle wave, exponential decay over 12ms).
     */
    internal fun synthesizeInterStationTick(): ShortArray {
        val totalSamples = (SAMPLE_RATE * 0.015).roundToInt()
        val out = ShortArray(totalSamples)
        var phase = 0.0
        val f0 = 920.0
        val f1 = 340.0
        val rampDur = 0.011
        val gain0 = 0.14
        val decayRate = ln(0.0001 / 0.022) / 0.012 // exponential decay matching WebAudio ramp

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = if (t < rampDur) {
                f0 * exp(ln(f1 / f0) * (t / rampDur))
            } else f1
            phase = (phase + freq / SAMPLE_RATE) % 1.0
            // Triangle wave in [-1, 1]
            val tri = 4.0 * abs(phase - 0.5) - 1.0
            val env = if (t <= 0.014) gain0 * exp(decayRate * t) else 0.0
            out[i] = (tri * env * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    /**
     * Warm resonant detent thud (220Hz -> 88Hz over 44ms) + soft analog-lock harmonic (`520 + idx*34` Hz).
     */
    internal fun synthesizeStationLock(idx: Int): ShortArray {
        val totalSamples = (SAMPLE_RATE * 0.062).roundToInt()
        val out = ShortArray(totalSamples)
        var thudPhase = 0.0
        var lockPhase = 0.0
        val thudDecay = ln(0.0001 / 0.062) / 0.048
        val lockFreq = 520.0 + idx * 34.0
        val lockDecay = ln(0.0001 / 0.020) / 0.048

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            // Thud component
            val thudFreq = if (t < 0.044) {
                220.0 * exp(ln(88.0 / 220.0) * (t / 0.044))
            } else 88.0
            thudPhase += (2.0 * PI * thudFreq) / SAMPLE_RATE
            val thudSample = if (t <= 0.052) {
                sin(thudPhase) * (0.28 * exp(thudDecay * t))
            } else 0.0

            // Lock harmonic starting at +8ms
            val lockSample = if (t in 0.008..0.060) {
                val lt = t - 0.008
                lockPhase += (2.0 * PI * lockFreq) / SAMPLE_RATE
                sin(lockPhase) * (0.10 * exp(lockDecay * lt))
            } else 0.0

            val mixed = (thudSample + lockSample).coerceIn(-0.95, 0.95)
            out[i] = (mixed * Short.MAX_VALUE).roundToInt().toShort()
        }
        return out
    }

    private suspend fun playStaticPcm(samples: ShortArray, durationMs: Long) {
        runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes((samples.size * 2).coerceAtLeast(AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            delay(durationMs + 25L)
            runCatching { track.stop() }
            track.release()
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun vibrateLightTick(context: Context) {
        runCatching {
            val vib = resolveVibrator(context) ?: return
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                vib.vibrate(VibrationEffect.createOneShot(8L, 60))
            }
        }
    }

    private fun vibrateStationLock(context: Context) {
        runCatching {
            val vib = resolveVibrator(context) ?: return
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_THUD)
            ) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.75f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.65f, 18)
                    .compose()
                vib.vibrate(effect)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                vib.vibrate(VibrationEffect.createOneShot(18L, 140))
            }
        }
    }

    fun isSystemReduceMotionEnabled(context: Context): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return scale <= 0.01f
    }
}

@Composable
fun rememberScannerMotionEnabled(userMotionEnabled: Boolean): Boolean {
    val context = LocalContext.current
    val systemReduceMotion = remember(context) { ScannerFeedback.isSystemReduceMotionEnabled(context) }
    return userMotionEnabled && !systemReduceMotion
}
