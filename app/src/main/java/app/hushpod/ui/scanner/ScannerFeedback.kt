package app.hushpod.ui.scanner

import android.content.Context
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
 * 3. Preloaded `SoundPool` playback (zero per-tick AudioTrack allocations)
 * 4. Two-tier haptics with `VibrationAttributes.USAGE_TOUCH`
 * 5. Reactive OS Reduce Motion (`ANIMATOR_DURATION_SCALE == 0f`) + user `tuneMotionEnabled` check.
 */
object ScannerFeedback {

    private const val SAMPLE_RATE = 44_100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val tickSamples: ShortArray by lazy { synthesizeInterStationTick() }

    private val lock = Any()
    @Volatile
    private var soundPool: SoundPool? = null
    @Volatile
    private var tickSoundId: Int = 0
    @Volatile
    private var lockSoundIds: IntArray = IntArray(13)
    @Volatile
    private var loadedSounds: MutableSet<Int> = HashSet()
    @Volatile
    private var initStarted: Boolean = false

    @Volatile
    private var lastTickWallMs: Long = 0L

    private fun ensureSoundPoolInitialized(context: Context) {
        if (initStarted) return
        val appCtx = context.applicationContext
        synchronized(lock) {
            if (initStarted) return
            initStarted = true
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) {
                    synchronized(lock) { loadedSounds.add(sampleId) }
                }
            }
            soundPool = pool
            scope.launch {
                runCatching {
                    val dir = File(appCtx.cacheDir, "scanner_sfx").apply { mkdirs() }
                    val tickFile = File(dir, "detent_tick.wav")
                    if (!tickFile.exists() || tickFile.length() == 0L) {
                        writeWavPcm16(tickFile, tickSamples)
                    }
                    tickSoundId = pool.load(tickFile.absolutePath, 1)

                    val ids = IntArray(13)
                    for (idx in 0..12) {
                        val lockFile = File(dir, "station_lock_$idx.wav")
                        if (!lockFile.exists() || lockFile.length() == 0L) {
                            writeWavPcm16(lockFile, synthesizeStationLock(idx))
                        }
                        ids[idx] = pool.load(lockFile.absolutePath, 1)
                    }
                    lockSoundIds = ids
                }
            }
        }
    }

    fun releaseSoundPool() {
        synchronized(lock) {
            runCatching { soundPool?.release() }
            soundPool = null
            tickSoundId = 0
            lockSoundIds = IntArray(13)
            loadedSounds.clear()
            initStarted = false
        }
    }

    /** Loads the tick/lock samples ahead of time so the first turn of the dial is not silent. */
    fun prewarm(context: Context) {
        ensureSoundPoolInitialized(context)
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Station engagement, as in the mockup: a detent tick now and the lock thud 45ms later.
     */
    fun fireTuneEngage(context: Context, sfxEnabled: Boolean, channelIndex: Int, hapticsEnabled: Boolean = true) {
        val appCtx = context.applicationContext
        lastTickWallMs = 0L
        fireDetentTick(appCtx, sfxEnabled, hapticsEnabled)
        mainHandler.postDelayed({ fireStationLock(appCtx, sfxEnabled, channelIndex, hapticsEnabled) }, 45L)
    }

    fun fireDetentTick(context: Context, sfxEnabled: Boolean, hapticsEnabled: Boolean = true) {
        val now = System.currentTimeMillis()
        if (now - lastTickWallMs < 24L) return
        lastTickWallMs = now

        if (hapticsEnabled) vibrateLightTick(context)
        if (sfxEnabled) {
            ensureSoundPoolInitialized(context)
            val id = tickSoundId
            val pool = soundPool
            if (pool != null && id != 0 && synchronized(lock) { loadedSounds.contains(id) }) {
                pool.play(id, 0.85f, 0.85f, 1, 0, 1f)
            }
        }
    }

    fun fireStationLock(context: Context, sfxEnabled: Boolean, channelIndex: Int = 0, hapticsEnabled: Boolean = true) {
        if (hapticsEnabled) vibrateStationLock(context)
        if (sfxEnabled) {
            ensureSoundPoolInitialized(context)
            val clamped = channelIndex.coerceIn(0, 12)
            val id = lockSoundIds.getOrElse(clamped) { 0 }
            val pool = soundPool
            if (pool != null && id != 0 && synchronized(lock) { loadedSounds.contains(id) }) {
                pool.play(id, 1f, 1f, 2, 0, 1f)
            }
        }
    }

    private fun writeWavPcm16(file: File, samples: ShortArray) {
        val dataSize = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        val pcmBytes = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            for (s in samples) putShort(s)
        }.array()
        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmBytes)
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

    // Looked up once: detent ticks fire up to ~40 times a second from the touch handlers.
    @Volatile
    private var vibrator: Vibrator? = null
    @Volatile
    private var vibratorResolved = false

    private fun resolveVibrator(context: Context): Vibrator? {
        if (!vibratorResolved) {
            vibrator = context.applicationContext.getSystemService(VibratorManager::class.java)
                ?.defaultVibrator
                ?.takeIf { it.hasVibrator() }
            vibratorResolved = true
        }
        return vibrator
    }

    private val tickEffect: VibrationEffect by lazy { VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK) }

    private val touchVibrationAttributes: VibrationAttributes by lazy {
        VibrationAttributes.Builder()
            .setUsage(VibrationAttributes.USAGE_TOUCH)
            .build()
    }

    private fun vibrateLightTick(context: Context) {
        runCatching {
            val vib = resolveVibrator(context) ?: return
            vib.vibrate(tickEffect, touchVibrationAttributes)
        }
    }

    private fun vibrateStationLock(context: Context) {
        runCatching {
            val vib = resolveVibrator(context) ?: return
            if (!vib.hasVibrator()) return
            val effect = if (vib.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                    VibrationEffect.Composition.PRIMITIVE_THUD
                )
            ) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.75f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.65f, 18)
                    .compose()
            } else {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            }
            vib.vibrate(effect, touchVibrationAttributes)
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
fun rememberReduceMotionEnabled(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reduceMotion by remember(context) {
        mutableStateOf(ScannerFeedback.isSystemReduceMotionEnabled(context))
    }

    DisposableEffect(context, lifecycleOwner) {
        val resolver = context.contentResolver
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduceMotion = ScannerFeedback.isSystemReduceMotionEnabled(context)
            }
        }
        runCatching {
            resolver.registerContentObserver(uri, false, observer)
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reduceMotion = ScannerFeedback.isSystemReduceMotionEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    return reduceMotion
}

@Composable
fun rememberScannerMotionEnabled(userMotionEnabled: Boolean): Boolean {
    val systemReduceMotion = rememberReduceMotionEnabled()
    return userMotionEnabled && !systemReduceMotion
}
