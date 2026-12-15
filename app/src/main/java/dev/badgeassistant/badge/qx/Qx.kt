package dev.badgeassistant.badge.qx

import java.util.UUID

/**
 * The badge vendor's "QX" control protocol (docs/zrun-protocol.md §3.1). Written from the
 * protocol description and the HCI captures; no vendor code is used.
 *
 * Frame: 9E | sum8 | flags | cmd | lenLo lenHi | payload
 *  sum8  = (sum of bytes from offset 2 to the end) & 0xFF
 *  flags = bit7 read request, bits 6..3 serial, bit2 long frame (len + 6 > 20), bit1 ack wanted, bit0 response
 */
object Qx {
    const val MARK = 0x9E

    val SERVICE: UUID = UUID.fromString("c2e6fd00-e966-1000-8000-bef9c223df6a")
    val NOTIFY: UUID = UUID.fromString("c2e6fd01-e966-1000-8000-bef9c223df6a")
    val WRITE: UUID = UUID.fromString("c2e6fd02-e966-1000-8000-bef9c223df6a")
    val CONTROL: UUID = UUID.fromString("c2e6fd03-e966-1000-8000-bef9c223df6a")
    val ADVERTISED: UUID = UUID.fromString("0000fd00-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** First byte of the badge's 0xFF manufacturer data ("BAJI", badge). */
    const val ADV_TYPE_BADGE = 0xB3

    const val BIND = 0x60
    const val BIND_REPLY = 0x61
    const val BATTERY = 0x27
    /** Wraps every reply to [REQ_DATA]: {00, mask} before, {01, mask} after (docs/zrun-protocol.md 4.5). */
    const val DATA_SYNC = 0x21
    const val DATA_22 = 0x22 // sent for REQ_DATA mask 01
    const val DATA_24 = 0x24 // sent for REQ_DATA mask 04
    const val REQ_DATA = 0x29
    const val CAMERA = 0x81
    const val FILE_STATE = 0x87
    const val AI_RECORD = 0x8C
    const val BADGE_INFO_REQ = 0xC6
    const val BADGE_INFO = 0xC7
    const val FILE_TYPE = 0xDC
    const val CHAT_EVENT = 0xE0
    const val CHAT_VSTREAM = 0xE1
    const val CHAT_OPST = 0xE3
    const val CHAT_QUESTION = 0xE4
    const val CHAT_ANSWER = 0xE5
    const val RESPONSE = 0xFF

    /** 0xDC file types (docs §8.6). */
    const val FILE_IMAGE_CAPTURE = 0x08
    const val FILE_BADGE = 0x0C

    /** 0xE3 sub-commands sent by an AI chat screen (docs §8.6). */
    const val CHAT_SCREEN_OPEN = 0x0F
    const val CHAT_SCREEN_CLOSE = 0x10
    const val CHAT_MIC_START = 0x11
    const val CHAT_MIC_STOP = 0x12

    /** 0x81 values. */
    const val CAMERA_OPEN = 0x00
    const val CAMERA_CLOSE = 0x02
    const val CAMERA_WANTS_PREVIEW = 0x04
}

class QxFrame(val flags: Int, val cmd: Int, val payload: ByteArray) {
    val serial: Int get() = (flags shr 3) and 0x0F
    val wantsAck: Boolean get() = flags and 0x02 != 0
    val isResponse: Boolean get() = flags and 0x01 != 0
    override fun toString() = "QX cmd=%02X flags=%02X %s".format(cmd, flags, payload.toHex())
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

object QxCodec {
    fun encode(cmd: Int, payload: ByteArray, serial: Int, ackWanted: Boolean = true, response: Boolean = false): ByteArray {
        val total = payload.size + 6
        var flags = (serial and 0x0F) shl 3
        if (total > 20) flags = flags or 0x04
        if (ackWanted) flags = flags or 0x02
        if (response) flags = flags or 0x01
        val out = ByteArray(total)
        out[0] = Qx.MARK.toByte()
        out[2] = flags.toByte()
        out[3] = cmd.toByte()
        out[4] = (payload.size and 0xFF).toByte()
        out[5] = (payload.size shr 8).toByte()
        payload.copyInto(out, 6)
        out[1] = checksum(out).toByte()
        return out
    }

    /** Reply the phone sends when a badge frame has the ack bit set: 0xFF {cmd, 0}. */
    fun ack(cmd: Int, serial: Int): ByteArray =
        encode(Qx.RESPONSE, byteArrayOf(cmd.toByte(), 0), serial, ackWanted = false, response = true)

    fun checksum(frame: ByteArray, end: Int = frame.size): Int {
        var sum = 0
        for (i in 2 until end) sum += frame[i].toInt() and 0xFF
        return sum and 0xFF
    }
}

/** Reassembles QX frames from BLE notifications, which may split or join frames. */
class QxAssembler(private val maxBuffer: Int = 4096) {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<QxFrame> {
        buf += chunk
        val frames = mutableListOf<QxFrame>()
        while (true) {
            val start = buf.indexOfFirst { (it.toInt() and 0xFF) == Qx.MARK }
            if (start < 0) { buf = ByteArray(0); break }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 6) break
            val len = (buf[4].toInt() and 0xFF) or ((buf[5].toInt() and 0xFF) shl 8)
            val total = len + 6
            if (total > maxBuffer) { buf = buf.copyOfRange(1, buf.size); continue }
            if (buf.size < total) break
            val frame = buf.copyOfRange(0, total)
            buf = buf.copyOfRange(total, buf.size)
            if (QxCodec.checksum(frame) != (frame[1].toInt() and 0xFF)) continue
            frames += QxFrame(frame[2].toInt() and 0xFF, frame[3].toInt() and 0xFF, frame.copyOfRange(6, total))
        }
        return frames
    }

    fun reset() { buf = ByteArray(0) }
}

data class BadgeInfo(val screenW: Int, val screenH: Int, val pictureW: Int, val pictureH: Int, val freeKb: Long)

object QxParse {
    /**
     * "Open the AI chat screen" (`0xE0 {05}`) when no chat screen of ours is open: the owner picked
     * Apps -> ChatGPT in the badge's swipe-down menu (device, 2026-12-01). The badge closes it again
     * ~0.1 s later unless an app answers.
     */
    fun isMenuChat(cmd: Int, first: Int?, chatOpen: Boolean): Boolean = cmd == Qx.CHAT_EVENT && first == 5 && !chatOpen

    /** Replies to the phone's own requests (acks, info, battery and its data-sync wrapper): never a badge press. */
    fun isReplyToUs(cmd: Int): Boolean = cmd in setOf(Qx.RESPONSE, Qx.BADGE_INFO, Qx.BIND_REPLY, Qx.BATTERY, Qx.DATA_SYNC, Qx.DATA_22, Qx.DATA_24)

    private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)

    /** 0xC7 sub-command 1. */
    fun badgeInfo(f: QxFrame): BadgeInfo? {
        val p = f.payload
        if (f.cmd != Qx.BADGE_INFO || p.size < 13 || p[0].toInt() != 1) return null
        val mem = (u16(p, 9).toLong()) or (u16(p, 11).toLong() shl 16)
        return BadgeInfo(u16(p, 1), u16(p, 3), u16(p, 5), u16(p, 7), mem)
    }

    /** 0x27 {status, percent}. */
    fun battery(f: QxFrame): Int? =
        if (f.cmd == Qx.BATTERY && f.payload.size >= 2) f.payload[1].toInt() and 0xFF else null

    /** 0xFF {cmd, status} -> (cmd, status). */
    fun ack(f: QxFrame): Pair<Int, Int>? =
        if (f.cmd == Qx.RESPONSE && f.payload.size >= 2) (f.payload[0].toInt() and 0xFF) to (f.payload[1].toInt() and 0xFF) else null

    /** 0x61 first byte; 0 = bound. */
    fun bindState(f: QxFrame): Int? =
        if (f.cmd == Qx.BIND_REPLY && f.payload.isNotEmpty()) f.payload[0].toInt() and 0xFF else null
}
