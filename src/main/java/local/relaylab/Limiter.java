package local.relaylab;

public final class Limiter {

    public final int maxPerSecond;
    public final int maxTotal;
    public final long startNanos;

    private int sentTotal = 0;
    private long windowStartNanos = System.nanoTime();
    private int sentInWindow = 0;

    public Limiter(int maxPerSecond, int maxTotal) {
        this.maxPerSecond = maxPerSecond;
        this.maxTotal = maxTotal;
        this.startNanos = System.nanoTime();
    }

    public synchronized void acquire() {
        if (sentTotal >= maxTotal) {
            throw new LimiterExceeded("total budget exceeded:  " + sentTotal + " >= " + maxTotal);
        }
        long now = System.nanoTime();
        long elapsedMs = (now - windowStartNanos) / 1_000_000L;
        if (elapsedMs >= 1000) { windowStartNanos = now; sentInWindow = 0; }
        if (sentInWindow >= maxPerSecond) {
            long sleepMs = 1000 - elapsedMs;
            if (sleepMs > 0) { try { Thread.sleep(sleepMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
            windowStartNanos = System.nanoTime();
            sentInWindow = 0;
        }
        sentTotal++;
        sentInWindow++;
        long perDatagramMs = 1000 / maxPerSecond;
        if (perDatagramMs > 0) {
            try { Thread.sleep(perDatagramMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    public synchronized int sentTotal() { return sentTotal; }

    public double actualRate() {
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        if (elapsedMs <= 0) return 0;
        return sentTotal * 1000.0 / elapsedMs;
    }

    public static final class LimiterExceeded extends RuntimeException {
        public LimiterExceeded(String msg) { super(msg); }
    }
}