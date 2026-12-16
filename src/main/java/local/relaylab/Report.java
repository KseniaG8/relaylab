package local.relaylab;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Report {

    public int cyclesStarted;
    public int cyclesSuccess;
    public int cyclesFailed;
    public int cyclesCancelled;
    public int allocatedTotal;
    public int deletedConfirmed;
    public int activePeak;
    public int cleanupUnconfirmed;

    public int echoSent;
    public int echoVerified;
    public int echoTimeout;
    public int echoMismatch;
    public int echoDuplicate;
    public long payloadBytesSent;
    public long payloadBytesVerified;

    public int datagramsSent;
    public double sendWindowSec;
    public double actualRate;

    public final List<Long> rttMs = new ArrayList<>();
    public double goodputBytesPerSec;
    public double observationSec;

    public final List<String> notes = new ArrayList<>();

    public void toJson(File file) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("cycles_started", cyclesStarted);
        root.put("cycles_success", cyclesSuccess);
        root.put("cycles_failed", cyclesFailed);
        root.put("cycles_cancelled", cyclesCancelled);
        root.put("allocated_total", allocatedTotal);
        root.put("deleted_confirmed", deletedConfirmed);
        root.put("active_peak", activePeak);
        root.put("cleanup_unconfirmed", cleanupUnconfirmed);

        root.put("echo_sent", echoSent);
        root.put("echo_verified", echoVerified);
        root.put("echo_timeout", echoTimeout);
        root.put("echo_mismatch", echoMismatch);
        root.put("echo_duplicate", echoDuplicate);
        root.put("payload_bytes_sent", payloadBytesSent);
        root.put("payload_bytes_verified", payloadBytesVerified);

        root.put("datagrams_sent", datagramsSent);
        root.put("send_window_s", sendWindowSec);
        root.put("actual_rate_datagrams_per_s", actualRate);

        root.put("rtt_ms_n", rttMs.size());
        root.put("rtt_ms_p50", percentile(rttMs, 50));
        root.put("rtt_ms_p95", percentile(rttMs, 95));
        root.put("observation_s", observationSec);
        root.put("goodput_bytes_per_s", goodputBytesPerSec);

        root.put("notes", notes);

        ObjectMapper om = new ObjectMapper();
        om.enable(SerializationFeature.INDENT_OUTPUT);
        om.writeValue(file, root);
    }

    public void printSummary() {
        System.out.println("=== relaylab report ===");
        System.out.println("cycles_started       = " + cyclesStarted);
        System.out.println("cycles_success       = " + cyclesSuccess);
        System.out.println("cycles_failed        = " + cyclesFailed);
        System.out.println("cycles_cancelled     = " + cyclesCancelled);
        System.out.println("allocated_total      = " + allocatedTotal);
        System.out.println("deleted_confirmed    = " + deletedConfirmed);
        System.out.println("active_peak          = " + activePeak);
        System.out.println("cleanup_unconfirmed  = " + cleanupUnconfirmed);
        System.out.println("echo_sent            = " + echoSent);
        System.out.println("echo_verified        = " + echoVerified);
        System.out.println("echo_timeout         = " + echoTimeout);
        System.out.println("echo_mismatch        = " + echoMismatch);
        System.out.println("echo_duplicate       = " + echoDuplicate);
        System.out.println("payload_bytes_sent   = " + payloadBytesSent);
        System.out.println("payload_bytes_verified = " + payloadBytesVerified);
        System.out.println("datagrams_sent       = " + datagramsSent);
        System.out.printf("send_window_s        = %.3f%n", sendWindowSec);
        System.out.printf("actual_rate          = %.2f datagrams/s%n", actualRate);
        System.out.println("rtt_ms n=" + rttMs.size() + " p50=" + percentile(rttMs, 50)
                + " p95=" + percentile(rttMs, 95));
        System.out.printf("goodput              = %.2f bytes/s%n", goodputBytesPerSec);
        if (!notes.isEmpty()) {
            System.out.println("notes:");
            for (String n : notes) System.out.println("  - " + n);
        }
        double rate = echoSent == 0 ? 0 : 100.0 * echoVerified / echoSent;
        System.out.printf("echo success rate    = %.1f%%%n", rate);
    }

    public static long percentile(List<Long> values, int p) {
        if (values.isEmpty()) return -1;
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compare);
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        idx = Math.max(0, Math.min(sorted.size() - 1, idx));
        return sorted.get(idx);
    }
}