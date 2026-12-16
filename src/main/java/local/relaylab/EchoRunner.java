package local.relaylab;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.Arrays;

public final class EchoRunner {

    private static final SecureRandom RANDOM = new SecureRandom();
    public static final byte REQUEST_MARKER = 0x52;
    public static final byte REPLY_MARKER = 0x45;

    public static byte[] buildRequestPayload(int cycleId, int seq, int totalBytes) {
        int bodyLen = Math.max(1, totalBytes - 1 - 4 - 4);
        ByteBuffer bb = ByteBuffer.allocate(1 + 4 + 4 + bodyLen).order(ByteOrder.BIG_ENDIAN);
        bb.put(REQUEST_MARKER);
        bb.putInt(cycleId);
        bb.putInt(seq);
        byte[] body = new byte[bodyLen];
        RANDOM.nextBytes(body);
        bb.put(body);
        return bb.array();
    }

    public static byte[] buildReplyPayload(byte[] request) {
        byte[] reply = Arrays.copyOf(request, request.length);
        reply[0] = REPLY_MARKER;
        return reply;
    }
}