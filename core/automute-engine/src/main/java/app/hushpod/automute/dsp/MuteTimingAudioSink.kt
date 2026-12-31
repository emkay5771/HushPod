package app.hushpod.automute.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/**
 * Tells [processor] the real time of the audio it's about to get, so words are muted where they are.
 *
 * Media3's own position is wrong for this once a file starts partway through. AAC and MP3 files have a little silence
 * added at both ends, and [AudioProcessor.StreamMetadata.positionOffsetUs][androidx.media3.common.audio.AudioProcessor.StreamMetadata]
 * has both taken off it, wherever playback starts. That put mutes up to 0.15 s off.
 */
@OptIn(UnstableApi::class)
class MuteTimingAudioSink(sink: AudioSink, private val processor: AutoMuteAudioProcessor) : ForwardingAudioSink(sink) {
    private var streamOffsetUs = 0L

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        processor.nextEncoderDelayFrames = audioSinkConfig.format.encoderDelay.coerceAtLeast(0)
        super.configure(audioSinkConfig)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        streamOffsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        processor.bufferPositionUs = presentationTimeUs - streamOffsetUs
        try {
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        } finally {
            processor.bufferPositionUs = C.TIME_UNSET
        }
    }
}
