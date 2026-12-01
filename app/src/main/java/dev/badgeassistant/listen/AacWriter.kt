package dev.badgeassistant.listen

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/** Encodes 16-bit mono PCM to AAC-LC in an .m4a file (32 kbps is about 14 MB per hour). */
class AacWriter(file: File, private val sampleRate: Int = 16_000, bitRate: Int = 32_000) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var samples = 0L
    private var closed = false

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
        while (pos < pcm.size) {
            val idx = codec.dequeueInputBuffer(10_000)
            if (idx < 0) { drain(false); continue }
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
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        runCatching {
            val idx = codec.dequeueInputBuffer(100_000)
            if (idx >= 0) codec.queueInputBuffer(idx, 0, 0, samples * 1_000_000L / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
        }
        runCatching { codec.stop() }
        codec.release()
        runCatching { if (track >= 0) muxer.stop() }
        muxer.release()
    }

    private fun drain(toEnd: Boolean) {
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (toEnd) 10_000 else 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!toEnd) return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                idx >= 0 -> {
                    val out = codec.getOutputBuffer(idx)!!
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && track >= 0) muxer.writeSampleData(track, out, info)
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }
}
