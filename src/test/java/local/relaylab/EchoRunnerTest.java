package local.relaylab;

import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class EchoRunnerTest {

    @Test
    void requestPayloadStartsWithMarkerAndContainsCycleSeq() {
        byte[] p = EchoRunner.buildRequestPayload(3, 7, 128);
        assertEquals(128, p.length);
        assertEquals(EchoRunner.REQUEST_MARKER, p[0]);
        int cycle = ((p[1] & 0xFF) << 24) | ((p[2] & 0xFF) << 16) | ((p[3] & 0xFF) << 8) | (p[4] & 0xFF);
        int seq = ((p[5] & 0xFF) << 24) | ((p[6] & 0xFF) << 16) | ((p[7] & 0xFF) << 8) | (p[8] & 0xFF);
        assertEquals(3, cycle);
        assertEquals(7, seq);
    }

    @Test
    void replyChangesMarkerAndPreservesBody() {
        byte[] req = EchoRunner.buildRequestPayload(0, 0, 128);
        byte[] rep = EchoRunner.buildReplyPayload(req);
        assertEquals(EchoRunner.REPLY_MARKER, rep[0]);
        assertArrayEquals(Arrays.copyOfRange(req, 1, req.length), Arrays.copyOfRange(rep, 1, rep.length));
    }

    @Test
    void byteToByteCompareDetectsMismatch() {
        byte[] req = EchoRunner.buildRequestPayload(0, 0, 128);
        byte[] rep = EchoRunner.buildReplyPayload(req);
        assertTrue(Arrays.equals(rep, rep));
        rep[10] ^= 0xFF;
        assertFalse(Arrays.equals(EchoRunner.buildReplyPayload(req), rep));
    }
}