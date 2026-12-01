package dev.badgeassistant.listen

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Encodes 16-bit mono PCM to AAC-LC as an ADTS stream (.aac, 32 kbps, about 14 MB per hour). Each
 * frame carries its own header, so a file cut off by a crash still plays up to that point (an MP4
 * container would need its index written at the end).
 */
class AacWriter(file: File, private val sampleRate: Int = 16_000, bitRate: Int = 32_000) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val out = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
    private val info = MediaCodec.BufferInfo()
    private var samples = 0L
    private var closed = false
    private var frameBuf = ByteArray(2048)

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    @Synchronized
    fun write(pcm: ShortArray) {
        if (closed) return
        var pos = 0
        val deadline = System.currentTimeMillis() + 2_000
        while (pos < pcm.size) {
            val idx = codec.dequeueInputBuffer(10_000)
            if (idx < 0) {
                drain(false)
                if (System.currentTimeMillis() > deadline) return // encoder stuck: drop this chunk rather than block the mic
                continue
            }
            val buf = codec.getInputBuffer(idx)!!
            buf.clear()
            buf.order(java.nio.ByteOrder.LITTLE_ENDIAN) // PCM is little-endian; ByteBuffers default to big
            val n = minOf(pcm.size - pos, buf.remaining() / 2)
            for (i in 0 until n) buf.putShort(pcm[pos + i])
            codec.queueInputBuffer(idx, 0, n * 2, samples * 1_000_000L / sampleRate, 0)
            samples += n
            pos += n
            drain(false)
        }
        if (samples % (sampleRate * 10L) < pcm.size) runCatching { out.flush() } // about every 10 s
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        runCatching {
            val idx = codec.dequeueInputBuffer(100_000)
            if (idx >= 0) {
                codec.queueInputBuffer(idx, 0, 0, samples * 1_000_000L / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(true)
            }
        }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { out.flush(); out.close() }
    }

    /** Writes encoded frames out. When [toEnd], waits for end of stream, but never more than 2 s. */
    private fun drain(toEnd: Boolean) {
        val deadline = System.currentTimeMillis() + 2_000
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (toEnd) 10_000 else 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!toEnd || System.currentTimeMillis() > deadline) return
                idx >= 0 -> {
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0) {
                        val data = codec.getOutputBuffer(idx)!!
                        if (frameBuf.size < info.size) frameBuf = ByteArray(info.size)
                        data.position(info.offset); data.get(frameBuf, 0, info.size)
                        out.write(adtsHeader(info.size))
                        out.write(frameBuf, 0, info.size)
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                // INFO_OUTPUT_FORMAT_CHANGED and others: nothing to do for raw ADTS
            }
        }
    }

    /** 7-byte ADTS header for one AAC-LC frame of [size] bytes, mono, at [sampleRate]. */
    private fun adtsHeader(size: Int): ByteArray {
        val len = size + 7
        val freq = FREQ_INDEX[sampleRate] ?: 8
        val profile = 1 // AAC LC (object type 2) - 1
        val channels = 1
        return byteArrayOf(
            0xFF.toByte(),
            0xF1.toByte(),
            ((profile shl 6) or (freq shl 2) or (channels shr 2)).toByte(),
            (((channels and 3) shl 6) or (len shr 11)).toByte(),
            ((len shr 3) and 0xFF).toByte(),
            (((len and 7) shl 5) or 0x1F).toByte(),
            0xFC.toByte(),
        )
    }

    private companion object {
        val FREQ_INDEX = mapOf(48_000 to 3, 44_100 to 4, 32_000 to 5, 24_000 to 6, 22_050 to 7, 16_000 to 8, 8_000 to 11)
    }
}
