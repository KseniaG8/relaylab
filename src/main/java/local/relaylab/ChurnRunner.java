package local.relaylab;

import local.relaylab.turn.TurnClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ChurnRunner {

    public interface DatagramSink {
        void onSend();
    }

    public static Report run(String host, int port, String user, String password, String realm,
                             int cycles, int echoPerCycle, int payloadBytes, int echoTimeoutMs,
                             DatagramSink sink) throws IOException {
        Report r = new Report();
        long t0 = System.nanoTime();
        int active = 0;

        List<Long> rtts = new ArrayList<>();

        for (int cycle = 0; cycle < cycles; cycle++) {
            r.cyclesStarted++;
            boolean ok = false;
            TurnClient a = null, b = null;
            try {
                a = new TurnClient("A-c" + cycle, host, port, user, password, realm);
                b = new TurnClient("B-c" + cycle, host, port, user, password, realm);
                a.allocate(); sink.onSend();
                b.allocate(); sink.onSend();
                r.allocatedTotal += 2;
                active += 2;
                if (active > r.activePeak) r.activePeak = active;

                if (a.relayedAddress.equals(b.relayedAddress)) {
                    throw new IOException("cycle " + cycle + ": same relay address");
                }

                a.createPermission(b.relayedAddress); sink.onSend();
                b.createPermission(a.relayedAddress); sink.onSend();

                int verified = 0;
                for (int seq = 0; seq < echoPerCycle; seq++) {
                    byte[] payload = EchoRunner.buildRequestPayload(cycle, seq, payloadBytes);
                    long et0 = System.nanoTime();
                    a.sendToPeer(b.relayedAddress, payload); sink.onSend();
                    r.echoSent++;
                    r.payloadBytesSent += payload.length;

                    TurnClient.IncomingData fromA = b.receiveData(echoTimeoutMs);
                    if (fromA == null) { r.echoTimeout++; continue; }
                    if (fromA.data.length < 1 || fromA.data[0] != EchoRunner.REQUEST_MARKER) {
                        r.echoMismatch++; continue;
                    }
                    byte[] reply = EchoRunner.buildReplyPayload(fromA.data);
                    b.sendToPeer(a.relayedAddress, reply); sink.onSend();

                    TurnClient.IncomingData echo = a.receiveData(echoTimeoutMs);
                    if (echo == null) { r.echoTimeout++; continue; }
                    if (java.util.Arrays.equals(reply, echo.data)) {
                        r.echoVerified++;
                        r.payloadBytesVerified += echo.data.length;
                        rtts.add((System.nanoTime() - et0) / 1_000_000);
                        verified++;
                    } else {
                        r.echoMismatch++;
                    }
                }

                int lifeA = a.refresh(600); sink.onSend();
                int lifeB = b.refresh(600); sink.onSend();

                boolean delA = deleteAllocation(a, r); sink.onSend();
                boolean delB = deleteAllocation(b, r); sink.onSend();
                if (delA) active--;
                if (delB) active--;

                ok = verified > 0 && delA && delB;
            } catch (Exception e) {
                r.cyclesFailed++;
                r.notes.add("cycle " + cycle + " failed: " + e.getMessage());
            } finally {
                if (a != null) try { a.close(); } catch (Exception ignore) {}
                if (b != null) try { b.close(); } catch (Exception ignore) {}
            }
            if (ok) r.cyclesSuccess++;
        }

        r.rttMs.addAll(rtts);
        long elapsedNanos = System.nanoTime() - t0;
        r.observationSec = elapsedNanos / 1_000_000_000.0;
        if (r.observationSec > 0) {
            r.goodputBytesPerSec = r.payloadBytesVerified / r.observationSec;
        }
        return r;
    }

    private static boolean deleteAllocation(TurnClient c, Report r) {
        try {
            int lt = c.refresh(0);
            if (lt == 0) {
                r.deletedConfirmed++;
                return true;
            }
            r.cleanupUnconfirmed++;
            r.notes.add(c.name + ": Refresh(0) returned lifetime=" + lt);
            return false;
        } catch (Exception e) {
            r.cleanupUnconfirmed++;
            r.notes.add(c.name + ": cleanup failed: " + e.getMessage());
            return false;
        }
    }
}