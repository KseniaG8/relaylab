package local.relaylab;

import local.relaylab.turn.TurnClient;

import java.util.HashMap;
import java.util.Map;

public class Main {

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = parseArgs(args);

        if (opts.containsKey("--help") || opts.containsKey("-h")) { printHelp(); return; }
        if (opts.containsKey("--version")) { System.out.println("relaylab v0.1.0"); return; }

        boolean dryRun = opts.containsKey("--dry-run");
        boolean allocateOnly = opts.containsKey("--allocate-only");
        boolean echoOnly = opts.containsKey("--echo-only");

        String server = opts.getOrDefault("--server", "127.0.0.1:3478");
        String user = opts.getOrDefault("--user", System.getenv().getOrDefault("TURN_USER", "relaylab"));
        String password = opts.getOrDefault("--password", System.getenv().getOrDefault("TURN_PASSWORD", ""));
        String realm = opts.getOrDefault("--realm", System.getenv().getOrDefault("TURN_REALM", "relaylab.local"));
        int cycles = parseInt(opts.getOrDefault("--cycles", "10"), "--cycles");
        int echoPerCycle = parseInt(opts.getOrDefault("--echo-per-cycle", "5"), "--echo-per-cycle");
        int payloadBytes = parseInt(opts.getOrDefault("--payload-bytes", "128"), "--payload-bytes");

        if (cycles < 1 || cycles > 10) fail("--cycles must be in [1, 10], got " + cycles);
        if (echoPerCycle < 1 || echoPerCycle > 5) fail("--echo-per-cycle must be in [1, 5], got " + echoPerCycle);
        if (payloadBytes < 64 || payloadBytes > 512) fail("--payload-bytes must be in [64, 512], got " + payloadBytes);
        if (password == null || password.isEmpty()) fail("TURN_PASSWORD is empty. Set it via env or --password.");

        String host; int port;
        int colon = server.lastIndexOf(':');
        if (colon < 0) fail("--server must be host:port, got: " + server);
        host = server.substring(0, colon);
        port = parseInt(server.substring(colon + 1), "--server port");

        System.out.println("relaylab v0.1.0");
        System.out.println("  server        = " + server);
        System.out.println("  user          = " + user);
        System.out.println("  realm         = " + realm);
        System.out.println("  cycles        = " + cycles);
        System.out.println("  echoPerCycle  = " + echoPerCycle);
        System.out.println("  payloadBytes  = " + payloadBytes);
        System.out.println("  dryRun        = " + dryRun);
        System.out.println("  allocateOnly  = " + allocateOnly);
        System.out.println("  echoOnly      = " + echoOnly);

        if (dryRun) {
            System.out.println("dry-run: no network operations performed.");
            return;
        }

        try (TurnClient a = new TurnClient("A", host, port, user, password, realm);
             TurnClient b = new TurnClient("B", host, port, user, password, realm)) {

            System.out.println("client A local port = " + a.localPort());
            System.out.println("client B local port = " + b.localPort());
            if (a.localPort() == b.localPort()) fail("A and B share UDP port");

            a.allocate();
            b.allocate();

            System.out.println("A: mapped  = " + a.mappedAddress);
            System.out.println("A: relayed = " + a.relayedAddress + " lifetime=" + a.lifetimeSeconds);
            System.out.println("B: mapped  = " + b.mappedAddress);
            System.out.println("B: relayed = " + b.relayedAddress + " lifetime=" + b.lifetimeSeconds);

            if (a.relayedAddress.equals(b.relayedAddress)) {
                fail("A and B got the same XOR-RELAYED-ADDRESS");
            }
            System.out.println("v0.1 Allocate/auth OK: two distinct XOR-RELAYED-ADDRESS");

            if (allocateOnly) {
                System.out.println("--allocate-only: done, no data plane.");
                return;
            }

            a.createPermission(b.relayedAddress);
            b.createPermission(a.relayedAddress);
            System.out.println("permissions: A allows " + b.relayedAddress + ", B allows " + a.relayedAddress);

            if (echoOnly) {
                EchoRunner.Stats s = EchoRunner.runEcho(a, b, echoPerCycle, payloadBytes, 3000);
                printStats("echo-only", s);
                return;
            }

            System.out.println("churn not implemented yet (v1.0).");
            System.exit(2);
        }
    }

    private static void printStats(String label, EchoRunner.Stats s) {
        System.out.println("--- " + label + " ---");
        System.out.println("echo_sent       = " + s.echoSent);
        System.out.println("echo_verified   = " + s.echoVerified);
        System.out.println("echo_timeout    = " + s.echoTimeout);
        System.out.println("echo_mismatch   = " + s.echoMismatch);
        System.out.println("echo_duplicate  = " + s.echoDuplicate);
        System.out.println("payload_bytes_sent     = " + s.payloadBytesSent);
        System.out.println("payload_bytes_verified = " + s.payloadBytesVerified);
        if (!s.rttMs.isEmpty()) {
            long min = s.rttMs.stream().mapToLong(Long::longValue).min().orElse(0);
            long max = s.rttMs.stream().mapToLong(Long::longValue).max().orElse(0);
            System.out.println("rtt_ms: n=" + s.rttMs.size() + " min=" + min + " max=" + max);
        }
        double rate = s.echoSent == 0 ? 0 : (100.0 * s.echoVerified / s.echoSent);
        System.out.printf("echo success rate = %.1f%%%n", rate);
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opts = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--") && i + 1 < args.length && !args[i + 1].startsWith("--")) {
                opts.put(a, args[i + 1]); i++;
            } else {
                opts.put(a, "true");
            }
        }
        return opts;
    }

    private static int parseInt(String v, String name) {
        try { return Integer.parseInt(v); }
        catch (NumberFormatException e) { fail(name + " must be an integer, got: " + v); return 0; }
    }

    private static void fail(String msg) { System.err.println("error: " + msg); System.exit(1); }

    private static void printHelp() {
        System.out.println("""
            relaylab v0.1.0 - controlled TURN UDP testing CLI

            Usage:
              relaylab --server 172.28.0.10:3478 --user relaylab --password <secret>
               [--realm relaylab.local]
               [--cycles 10] [--echo-per-cycle 5] [--payload-bytes 128]
               [--allocate-only] [--echo-only] [--dry-run] [--help] [--version]

            Options:
              --server <host:port>    coturn endpoint
              --user <name>           TURN username (or env TURN_USER)
              --password <secret>     TURN password (or env TURN_PASSWORD)
              --realm <realm>         TURN realm (or env TURN_REALM)
              --cycles <n>            churn cycles, 1..10 (default 10)
              --echo-per-cycle <n>    echo packets per cycle, 1..5 (default 5)
              --payload-bytes <n>     payload size, 64..512 (default 128)
              --allocate-only         only Allocate/auth A+B
              --echo-only             one cycle: Allocate + permissions + echo
              --dry-run               validate params, no network
              --help, -h              this help
              --version               version string
            """);
    }
}