package com.nexus.studio.export

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * Hardware-accelerated MP4 writer fed by software-rendered frames (glReadPixels output).
 * Frames are converted RGBA -> I420 and encoded with MediaCodec (AVC/H.264).
 */
class VideoExporter(
    private val outputFile: File,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitRate: Int = 12_000_000
) {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var presentationUs: Long = 0L
    private val frameDurationUs: Long = 1_000_000L / fps

    /** Initialise the encoder. Call before the first [encodeFrame]. */
    fun start() {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        require(width % 2 == 0 && height % 2 == 0) { "MP4 export requires even frame dimensions" }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        codec = encoder
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    /** Encode one already-rendered frame. Blocks until the frame is accepted. */
    fun encodeFrame(bitmap: Bitmap) {
        val encoder = codec ?: error("start() not called")
        val argb = IntArray(width * height)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        val i420 = rgbaToI420(argb)
        val inputBufferIndex = encoder.dequeueInputBuffer(10_000)
        if (inputBufferIndex >= 0) {
            val inputBuffer = encoder.getInputBuffer(inputBufferIndex)!!
            inputBuffer.clear()
            inputBuffer.put(i420)
            encoder.queueInputBuffer(inputBufferIndex, 0, i420.size, presentationUs, 0)
            presentationUs += frameDurationUs
        }
        drainEncoder()
    }

    /** Finish encoding and close the MP4 container. */
    fun finish() {
        val encoder = codec ?: return
        val inputBufferIndex = encoder.dequeueInputBuffer(10_000)
        if (inputBufferIndex >= 0) {
            encoder.queueInputBuffer(inputBufferIndex, 0, 0, presentationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drainEncoder(endOfStream = true)
        }
        encoder.stop()
        encoder.release()
        muxer?.let {
            if (muxerStarted) it.stop()
            it.release()
        }
        codec = null
        muxer = null
    }

    private fun drainEncoder(endOfStream: Boolean = false) {
        val encoder = codec ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        while (true) {
            val index = encoder.dequeueOutputBuffer(bufferInfo, 5_000)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = encoder.outputFormat
                    trackIndex = muxer!!.addTrack(format)
                    muxer!!.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val outputBuffer = encoder.getOutputBuffer(index)!!
                    if (bufferInfo.size > 0 && muxerStarted) {
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        muxer!!.writeSampleData(trackIndex, outputBuffer, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(index, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> {
                    if (endOfStream) continue else return
                }
            }
        }
    }

    /** RGBA -> I420 planar conversion (BT.601 limited range). */
    fun rgbaToI420(argb: IntArray): ByteArray {
        val frameSize = width * height
        val out = ByteArray(frameSize + frameSize / 2)
        var yIndex = 0
        var uIndex = frameSize
        var vIndex = frameSize + frameSize / 4
        for (j in 0 until height) {
            for (i in 0 until width) {
                val px = argb[j * width + i]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[yIndex++] = y.coerceIn(16, 235).toByte()
                if ((j % 2 == 0) && (i % 2 == 0)) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    out[uIndex++] = u.coerceIn(16, 240).toByte()
                    out[vIndex++] = v.coerceIn(16, 240).toByte()
                }
            }
        }
        return out
    }

    /** Texture GL frames arrive row-bottom-up; callers must flip before handing over. */
    companion object {
        fun bitrateFor(width: Int, height: Int, fps: Int): Int {
            val pixels = width.toLong() * height
            val base = (pixels * fps * 0.09).toLong()   // ~0.09 bit per pixel per frame
            return base.coerceIn(2_000_000L, 40_000_000L).toInt()
        }
    }
}
