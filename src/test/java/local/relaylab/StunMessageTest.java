package local.relaylab;

import local.relaylab.stun.StunMessage;
import local.relaylab.stun.StunMessage.Attr;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StunMessageTest {

    @Test
    void parseHeaderAndCookie() {
        byte[] tx = new byte[]{1,2,3,4,5,6,7,8,9,10,11,12};
        byte[] pkt = StunMessage.build(StunMessage.METHOD_BINDING | StunMessage.CLASS_REQUEST, tx, List.of());
        StunMessage m = StunMessage.parse(pkt);
        assertEquals(StunMessage.METHOD_BINDING, m.method());
        assertEquals(StunMessage.CLASS_REQUEST, m.msgClass());
        assertArrayEquals(tx, m.transactionId);
    }

    @Test
    void rejectTruncatedPacket() {
        byte[] pkt = new byte[10];
        assertThrows(StunMessage.StunFormatException.class, () -> StunMessage.parse(pkt));
    }

    @Test
    void rejectBadCookie() {
        byte[] tx = new byte[12];
        byte[] pkt = StunMessage.build(StunMessage.METHOD_BINDING, tx, List.of());
        pkt[4] = 0; pkt[5] = 0; pkt[6] = 0; pkt[7] = 0;
        assertThrows(StunMessage.StunFormatException.class, () -> StunMessage.parse(pkt));
    }

    @Test
    void xorMappedAddressRoundTrip() {
        byte[] tx = new byte[12];
        byte[] ip = new byte[]{(byte)192, (byte)168, 1, 10};
        int port = 5000;
        ByteBuffer bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        bb.put((byte)0); bb.put((byte)1);
        bb.putShort((short)(port ^ (StunMessage.COOKIE >> 16)));
        for (int i = 0; i < 4; i++) {
            int key = (StunMessage.COOKIE >>> (24 - 8*i)) & 0xFF;
            bb.put((byte)(ip[i] ^ key));
        }
        Attr a = new Attr(StunMessage.ATTR_XOR_MAPPED_ADDRESS, bb.array());
        byte[] pkt = StunMessage.build(StunMessage.METHOD_BINDING, tx, List.of(a));
        StunMessage m = StunMessage.parse(pkt);
        var addr = m.xorAddress(StunMessage.ATTR_XOR_MAPPED_ADDRESS);
        assertNotNull(addr);
        assertEquals(port, addr.getPort());
        assertEquals("192.168.1.10", addr.getAddress().getHostAddress());
    }

    @Test
    void errorCodeParsing() {
        byte[] val = new byte[]{0, 0, 4, 1, 0, 0, 0, 0};
        Attr a = new Attr(StunMessage.ATTR_ERROR_CODE, val);
        byte[] pkt = StunMessage.build(StunMessage.METHOD_BINDING | StunMessage.CLASS_ERROR,
                new byte[12], List.of(a));
        StunMessage m = StunMessage.parse(pkt);
        assertEquals(401, m.errorCode());
    }
}