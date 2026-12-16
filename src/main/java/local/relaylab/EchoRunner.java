package local.relaylab;

import local.relaylab.turn.TurnClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.*;

public final class EchoRunner {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte REQUEST_MARKER = 0x52;
    private static final byte REPLY_MARKER = 0x45;

    public static final class Stats {
        public int echoSent;
        public int echoVerified;
        public int echoTimeout;
        public int echoMismatch;
        public int echoDuplicate;
        public long payloadBytesSent;
        public long payloadBytesVerified;
        public final List<Long> rttMs = new ArrayList<>();
    }

    public static Stats runEcho(TurnClient a, TurnClient b, int count, int payloadBytes,
                                int timeoutMs) throws IOException {
        Stats s = new Stats();
        for (int seq = 0; seq < count; seq++) {
            byte[] payload = buildRequestPayload(seq, payloadBytes);
            long t0 = System.nanoTime();
            a.sendToPeer(b.relayedAddress, payload);
            s.echoSent++;
            s.payloadBytesSent += payload.length;

            TurnClient.IncomingData fromA = b.receiveData(timeoutMs);
            if (fromA == null) {
                s.echoTimeout++;
                continue;
            }
            byte[] received = fromA.data;
            if (received.length < 1 || received[0] != REQUEST_MARKER) {
                s.echoMismatch++;
                continue;
            }
            byte[] reply = buildReplyPayload(received);
            b.sendToPeer(a.relayedAddress, reply);

            TurnClient.IncomingData echo = a.receiveData(timeoutMs);
            if (echo == null) {
                s.echoTimeout++;
                continue;
            }
            long rtt = (System.nanoTime() - t0) / 1_000_000;
            if (Arrays.equals(reply, echo.data)) {
                s.echoVerified++;
                s.payloadBytesVerified += echo.data.length;
                s.rttMs.add(rtt);
            } else {
                s.echoMismatch++;
            }
        }
        return s;
    }

    private static byte[] buildRequestPayload(int seq, int totalBytes) {
        int bodyLen = Math.max(1, totalBytes - 1 - 4 - 4);
        ByteBuffer bb = ByteBuffer.allocate(1 + 4 + 4 + bodyLen).order(ByteOrder.BIG_ENDIAN);
        bb.put(REQUEST_MARKER);
        bb.putInt(0);
        bb.putInt(seq);
        byte[] body = new byte[bodyLen];
        RANDOM.nextBytes(body);
        bb.put(body);
        return bb.array();
    }

    private static byte[] buildReplyPayload(byte[] request) {
        byte[] reply = Arrays.copyOf(request, request.length);
        reply[0] = REPLY_MARKER;
        return reply;
    }
}