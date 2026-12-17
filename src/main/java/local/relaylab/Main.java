package local.relaylab;

import local.relaylab.turn.TurnClient;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class Main {

    private static final AtomicBoolean cancelled = new AtomicBoolean(false);

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = parseArgs(args);
        if (opts.containsKey("--help") || opts.containsKey("-h")) { printHelp(); return; }
        if (opts.containsKey("--version")) { System.out.println("relaylab v1.0.0"); return; }

        boolean dryRun = opts.containsKey("--dry-run");
        boolean allocateOnly = opts.containsKey("--allocate-only");
        boolean echoOnly = opts.containsKey("--echo-only");
        boolean stablePair = opts.containsKey("--stable-pair");

        String server = opts.getOrDefault("--server", "127.0.0.1:3478");
        String user = opts.getOrDefault("--user", System.getenv().getOrDefault("TURN_USER", "relaylab"));
        String password = opts.getOrDefault("--password", System.getenv().getOrDefault("TURN_PASSWORD", ""));
        String realm = opts.getOrDefault("--realm", System.getenv().getOrDefault("TURN_REALM", "relaylab.local"));
        int cycles = parseInt(opts.getOrDefault("--cycles", "10"), "--cycles");
        int echoPerCycle = parseInt(opts.getOrDefault("--echo-per-cycle", "5"), "--echo-per-cycle");
        int echoCount = parseInt(opts.getOrDefault("--echo-count", "50"), "--echo-count");
        int payloadBytes = parseInt(opts.getOrDefault("--payload-bytes", "128"), "--payload-bytes");
        int maxRate = parseInt(opts.getOrDefault("--max-rate", "20"), "--max-rate");
        int maxTotal = parseInt(opts.getOrDefault("--max-total", "1000"), "--max-total");
        String reportPath = opts.getOrDefault("--report", "report.json");
        int echoTimeoutMs = parseInt(opts.getOrDefault("--echo-timeout-ms", "3000"), "--echo-timeout-ms");
        long maxDurationMs = Long.parseLong(opts.getOrDefault("--max-duration-ms", "0"));

        if (cycles < 1 || cycles > 10) fail("--cycles must be in [1, 10], got " + cycles);
        if (echoPerCycle < 1 || echoPerCycle > 5) fail("--echo-per-cycle must be in [1, 5], got " + echoPerCycle);
        if (payloadBytes < 64 || payloadBytes > 512) fail("--payload-bytes must be in [64, 512], got " + payloadBytes);
        if (password == null || password.isEmpty()) fail("TURN_PASSWORD is empty.");

        String host; int port;
        int colon = server.lastIndexOf(':');
        if (colon < 0) fail("--server must be host:port");
        host = server.substring(0, colon);
        port = parseInt(server.substring(colon + 1), "--server port");

        System.out.println("relaylab v1.0.0");
        System.out.println("  server        = " + server);
        System.out.println("  user          = " + user);
        System.out.println("  realm         = " + realm);
        System.out.println("  cycles        = " + cycles);
        System.out.println("  echoPerCycle  = " + echoPerCycle);
        System.out.println("  payloadBytes  = " + payloadBytes);
        System.out.println("  maxRate       = " + maxRate + "/s");
        System.out.println("  maxTotal      = " + maxTotal);
        System.out.println("  report        = " + reportPath);
        System.out.println("  stablePair    = " + stablePair);
        if (stablePair) System.out.println("  echoCount     = " + echoCount);
        if (maxDurationMs > 0) System.out.println("  maxDurationMs = " + maxDurationMs);

        if (dryRun) { System.out.println("dry-run: no network operations."); return; }

        final Limiter limiter = new Limiter(maxRate, maxTotal);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            cancelled.set(true);
            System.out.println("SIGINT received: finishing current cycle and cleanup...");
        }));

        if (maxDurationMs > 0) {
            new Thread(() -> {
                try { Thread.sleep(maxDurationMs); } catch (InterruptedException ignore) {}
                cancelled.set(true);
                System.out.println("timeout reached (" + maxDurationMs + " ms): cancelling...");
            }).start();
        }

        if (allocateOnly) {
            try (TurnClient a = new TurnClient("A", host, port, user, password, realm);
                 TurnClient b = new TurnClient("B", host, port, user, password, realm)) {
                a.allocate(); b.allocate();
                System.out.println("A relayed = " + a.relayedAddress);
                System.out.println("B relayed = " + b.relayedAddress);
                if (a.relayedAddress.equals(b.relayedAddress)) fail("same relay address");
                System.out.println("Allocate/auth OK: two distinct XOR-RELAYED-ADDRESS");
            }
            return;
        }

        if (echoOnly) cycles = 1;

        Report report = null;
        try {
            if (stablePair) {
                report = ChurnRunner.runStablePair(host, port, user, password, realm,
                        echoCount, payloadBytes, echoTimeoutMs,
                        () -> { if (!cancelled.get()) limiter.acquire(); },
                        () -> cancelled.get());
            } else {
                report = ChurnRunner.run(host, port, user, password, realm,
                        cycles, echoPerCycle, payloadBytes, echoTimeoutMs,
                        () -> { if (!cancelled.get()) limiter.acquire(); },
                        () -> cancelled.get());
            }
        } finally {
            if (report != null) {
                report.datagramsSent = limiter.sentTotal();
                report.sendWindowSec = (System.nanoTime() - limiter.startNanos) / 1_000_000_000.0;
                report.actualRate = limiter.actualRate();
                report.printSummary();
                File f = new File(reportPath);
                try {
                    report.toJson(f);
                    System.out.println("report written: " + f.getAbsolutePath());
                } catch (Exception e) {
                    System.err.println("failed to write report: " + e.getMessage());
                }
            }
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opts = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--") && i + 1 < args.length && !args[i + 1].startsWith("--")) {
                opts.put(a, args[i + 1]); i++;
            } else opts.put(a, "true");
        }
        return opts;
    }

    private static int parseInt(String v, String name) {
        try { return Integer.parseInt(v); }
        catch (NumberFormatException e) { fail(name + " must be integer: " + v); return 0; }
    }

    private static void fail(String msg) { System.err.println("error: " + msg); System.exit(1); }

    private static void printHelp() {
        System.out.println("""
            relaylab v1.0.0 - controlled TURN UDP testing CLI

            Usage:
              relaylab --server 172.28.0.10:3478 --user relaylab --password <secret>
               [--realm relaylab.local]
               [--cycles 10] [--echo-per-cycle 5] [--payload-bytes 128]
               [--stable-pair] [--echo-count 50]
               [--max-duration-ms <n>]
               [--max-rate 20] [--max-total 1000]
               [--report report.json] [--echo-timeout-ms 3000]
               [--allocate-only] [--echo-only] [--dry-run] [--help] [--version]
            """);
    }
}