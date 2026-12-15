package dev.badgeassistant.badge.qx

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test vectors are real frames from the 2026-11-30 HCI snoop captures (docs/zrun-protocol.md §8). */
class QxTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun `encodes bind exactly as captured`() {
        val payload = hex("06 366cb8bb0000 366cb8bb0000")
        assertArrayEquals(hex("9ea70a600d00" + "06366cb8bb0000366cb8bb0000"), QxCodec.encode(0x60, payload, serial = 1))
    }

    @Test fun `encodes short commands exactly as captured`() {
        assertArrayEquals(hex("9e2a62c6010001"), QxCodec.encode(0xC6, hex("01"), serial = 12))
        assertArrayEquals(hex("9e637adc01000c"), QxCodec.encode(0xDC, hex("0c"), serial = 15))
        assertArrayEquals(hex("9e202ae302000f02"), QxCodec.encode(0xE3, hex("0f02"), serial = 5))
    }

    @Test fun `encodes ack response exactly as captured`() {
        assertArrayEquals(hex("9e5c39ff02002200"), QxCodec.ack(cmd = 0x22, serial = 7))
    }

    @Test fun `encodes frames without ack bit and with long-frame bit`() {
        assertArrayEquals(hex("9ed140e404006a6f6b65"), QxCodec.encode(0xE4, "joke".toByteArray(), serial = 8, ackWanted = false))
        val long = QxCodec.encode(0xE5, ByteArray(30), serial = 9, ackWanted = false)
        assertEquals(0x4c, long[2].toInt() and 0xFF)
    }

    @Test fun `assembles a frame split across notifications`() {
        val a = QxAssembler()
        assertTrue(a.feed(hex("9e6e0461260000322e3931312e312e302e340000")).isEmpty())
        assertTrue(a.feed(hex("005706008810c105810020800000000000000031")).isEmpty())
        val frames = a.feed(hex("2e302e30"))
        assertEquals(1, frames.size)
        assertEquals(0x61, frames[0].cmd)
        assertEquals(38, frames[0].payload.size)
        assertFalse(frames[0].wantsAck)
    }

    @Test fun `assembles back-to-back frames and skips garbage`() {
        val frames = QxAssembler().feed(hex("00 11 9e5679ff0200dc00 9ea531270200004b"))
        assertEquals(listOf(0xFF, 0x27), frames.map { it.cmd })
    }

    @Test fun `drops a frame with a bad checksum`() {
        assertTrue(QxAssembler().feed(hex("9e00312702000049")).isEmpty())
    }

    @Test fun `parses badge info, battery, ack and bind state`() {
        val info = QxAssembler().feed(hex("9e7a20c70d00016801680170017001d0010000")).single()
        assertEquals(BadgeInfo(360, 360, 368, 368, 464), QxParse.badgeInfo(info))
        assertEquals(75, QxParse.battery(QxAssembler().feed(hex("9ea531270200004b")).single()))
        assertEquals(0xDC to 0, QxParse.ack(QxAssembler().feed(hex("9e5679ff0200dc00")).single()))
        assertEquals(2, QxParse.bindState(QxAssembler().feed(hex("9e640061010002")).single()))
        assertNull(QxParse.badgeInfo(QxAssembler().feed(hex("9e1628c705002001000100")).single()))
    }

    @Test fun `marks frames that want an ack`() {
        val f = QxAssembler().feed(hex("9e93372215001a0b1e01e0010000000000000000" + "00000000000000")).single()
        assertEquals(0x22, f.cmd)
        assertTrue(f.wantsAck)
        assertEquals(6, f.serial)
    }

    // Device, 2026-12-01: the reply to our own battery request (0x21 sync wrapper, 0x27) unparked the badge.
    @Test fun repliesToOurOwnRequestsAreNotBadgeEvents() {
        for (cmd in listOf(0x21, 0x22, 0x24, 0x27, 0xFF, 0xC7, 0x61)) assertTrue("0x%02X".format(cmd), QxParse.isReplyToUs(cmd))
        for (cmd in listOf(0x81, 0xE0, 0xE1)) assertFalse("0x%02X".format(cmd), QxParse.isReplyToUs(cmd))
    }

    // Device, 2026-12-01: Apps -> ChatGPT in the badge's swipe-down menu sends 0xE0 {05 00}, then closes itself.
    @Test fun badgeMenuChatPickIsAnOpenWeDidNotAskFor() {
        assertTrue(QxParse.isMenuChat(0xE0, 5, chatOpen = false))
        assertFalse(QxParse.isMenuChat(0xE0, 5, chatOpen = true))
        assertFalse(QxParse.isMenuChat(0xE0, 6, chatOpen = false))
        assertFalse(QxParse.isMenuChat(0x81, 5, chatOpen = false))
    }
}
