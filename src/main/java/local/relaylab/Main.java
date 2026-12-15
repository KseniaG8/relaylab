package local.relaylab;

import java.util.HashMap;
import java.util.Map;

public class Main {

    public static void main(String[] args) {
        Map<String, String> opts = parseArgs(args);

        if (opts.containsKey("--help") || opts.containsKey("-h")) {
            printHelp();
            return;
        }

        if (opts.containsKey("--version")) {
            System.out.println("relaylab v0.1.0");
            return;
        }

        boolean dryRun = opts.containsKey("--dry-run");

        String server = opts.getOrDefault("--server", "127.0.0.1:3478");
        String user = opts.getOrDefault("--user", System.getenv().getOrDefault("TURN_USER", "relaylab"));
        String password = opts.getOrDefault("--password", System.getenv().getOrDefault("TURN_PASSWORD", ""));
        String realm = opts.getOrDefault("--realm", System.getenv().getOrDefault("TURN_REALM", "relaylab.local"));
        int cycles = parseInt(opts.getOrDefault("--cycles", "10"), "--cycles");
        int echoPerCycle = parseInt(opts.getOrDefault("--echo-per-cycle", "5"), "--echo-per-cycle");
        int payloadBytes = parseInt(opts.getOrDefault("--payload-bytes", "128"), "--payload-bytes");

        if (cycles < 1 || cycles > 10) {
            fail("--cycles must be in [1, 10], got " + cycles);
        }
        if (echoPerCycle < 1 || echoPerCycle > 5) {
            fail("--echo-per-cycle must be in [1, 5], got " + echoPerCycle);
        }
        if (payloadBytes < 64 || payloadBytes > 512) {
            fail("--payload-bytes must be in [64, 512], got " + payloadBytes);
        }
        if (password == null || password.isEmpty()) {
            fail("TURN_PASSWORD is empty. Set it via env or --password.");
        }

        System.out.println("relaylab v0.1.0");
        System.out.println("  server        = " + server);
        System.out.println("  user          = " + user);
        System.out.println("  realm         = " + realm);
        System.out.println("  cycles        = " + cycles);
        System.out.println("  echoPerCycle  = " + echoPerCycle);
        System.out.println("  payloadBytes  = " + payloadBytes);
        System.out.println("  dryRun        = " + dryRun);

        if (dryRun) {
            System.out.println("dry-run: no network operations performed.");
            return;
        }

        System.out.println("v0.1: Allocate/auth step is not implemented yet in this skeleton.");
        System.exit(2);
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opts = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--") && i + 1 < args.length && !args[i + 1].startsWith("--")) {
                opts.put(a, args[i + 1]);
                i++;
            } else {
                opts.put(a, "true");
            }
        }
        return opts;
    }

    private static int parseInt(String v, String name) {
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            fail(name + " must be an integer, got: " + v);
            return 0;
        }
    }

    private static void fail(String msg) {
        System.err.println("error: " + msg);
        System.exit(1);
    }

    private static void printHelp() {
        System.out.println("""
            relaylab v0.1.0 — controlled TURN UDP testing CLI

            Usage:
              relaylab --server 127.0.0.1:3478 --user relaylab --password <secret>
               [--realm relaylab.local]
               [--cycles 10] [--echo-per-cycle 5] [--payload-bytes 128]
               [--dry-run] [--help] [--version]

            Options:
              --server <host:port>    coturn endpoint (default 127.0.0.1:3478)
              --user <name>           TURN username (or env TURN_USER)
              --password <secret>     TURN password (or env TURN_PASSWORD)
              --realm <realm>         TURN realm (or env TURN_REALM)
              --cycles <n>            churn cycles, 1..10 (default 10)
              --echo-per-cycle <n>    echo packets per cycle, 1..5 (default 5)
              --payload-bytes <n>     payload size, 64..512 (default 128)
              --dry-run               validate params, no network
              --help, -h              this help
              --version               version string

            Limits (S1/S2/S3):
              <= 20 client->server UDP datagrams/sec
              <= 1000 datagrams per run
              new ops <= 60s, drain <= 40s, cleanup <= 10s, run <= 110s
            """);
    }
}