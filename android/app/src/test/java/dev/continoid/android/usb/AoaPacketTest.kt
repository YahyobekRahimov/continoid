package dev.continoid.android.usb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AoaPacketTest {
    @Test fun fixedSizeRecordsCarryAllBytes() {
        for (length in listOf(1, 511, 512, 1024, AoaPacket.MAX_PAYLOAD)) {
            val data = ByteArray(length) { it.toByte() }
            val record = AoaPacket.encode(data)
            assertEquals(AoaPacket.BYTES, record.size)
            assertArrayEquals(data, AoaPacket.decode(record))
        }
    }

    @Test fun incompleteAndEndRecordsDoNotDeliverBytes() {
        assertNull(AoaPacket.decode(ByteArray(3)))
        assertNull(AoaPacket.decode(ByteArray(AoaPacket.BYTES)))
        assertNull(AoaPacket.decode(ByteArray(AoaPacket.BYTES) { -1 }))
    }
}
