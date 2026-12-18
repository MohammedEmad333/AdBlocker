package com.example.adblocker;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;

import java.io.File;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Multi-threaded stress for the state the VPN service shares between its packet
 * loop, DNS pool, network callbacks, refresh workers and restarts. JVM-only: these
 * check invariants under contention, not real VPN behaviour on a device.
 */
public class ConcurrencyStressTest {
    @Rule public final Timeout timeout = Timeout.seconds(60);
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    private static final int THREADS = 8;

    /** Runs body(threadIndex) on THREADS threads released together; rethrows the first failure. */
    private static void race(int threads, ThrowingIntConsumer body) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        List<Thread> started = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int index = i;
            Thread t = new Thread(() -> {
                try {
                    start.await();
                    body.accept(index);
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
            t.start();
            started.add(t);
        }
        start.countDown();
        for (Thread t : started) t.join();
        if (failure.get() instanceof Exception) throw (Exception) failure.get();
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private interface ThrowingIntConsumer { void accept(int i) throws Exception; }

    // ----------------------------------------------------------------- refresh queues

    /**
     * Settings changes, the 30-minute timer and manual refreshes all call request()
     * while VPN restarts call reset(). Within one session at most one worker may drain,
     * and once everything settles the queue must still start a worker (no lost owner).
     */
    @Test public void filterRefreshQueueKeepsOneWorkerPerSessionAcrossRestarts() throws Exception {
        FilterRefreshQueue q = new FilterRefreshQueue();
        ExecutorService workers = Executors.newCachedThreadPool();
        Map<Long, AtomicInteger> draining = new ConcurrentHashMap<>();
        AtomicInteger violations = new AtomicInteger();
        AtomicInteger drained = new AtomicInteger();

        race(THREADS + 1, i -> {
            Random random = new Random(i);
            for (int n = 0; n < 3000; n++) {
                if (i == THREADS) {                 // lifecycle thread: stop + start
                    if (n % 50 == 0) q.reset();
                    Thread.yield();
                    continue;
                }
                long ticket = q.request(random.nextInt(10) == 0);
                if (ticket == FilterRefreshQueue.NO_WORKER) continue;
                workers.execute(() -> {
                    while (q.next(ticket) != null) {
                        AtomicInteger active = draining.computeIfAbsent(ticket, k -> new AtomicInteger());
                        if (active.incrementAndGet() > 1) violations.incrementAndGet();
                        drained.incrementAndGet();
                        Thread.yield();             // the "download"
                        active.decrementAndGet();
                    }
                });
            }
        });
        workers.shutdown();
        assertTrue(workers.awaitTermination(30, TimeUnit.SECONDS));

        assertEquals("two workers drained the same session", 0, violations.get());
        assertTrue(drained.get() > 0);
        long last = q.request(true);
        assertNotEquals("queue stuck with an owner that no longer runs",
                FilterRefreshQueue.NO_WORKER, last);
        assertEquals(Boolean.TRUE, q.next(last));
        assertNull(q.next(last));
    }

    /** Network callbacks race the recovery worker and restarts; the latest network must win. */
    @Test public void resolverRefreshQueueKeepsOneProbePerSessionAcrossRestarts() throws Exception {
        ResolverRefreshQueue<Integer> q = new ResolverRefreshQueue<>();
        ExecutorService workers = Executors.newCachedThreadPool();
        Map<Long, AtomicInteger> probing = new ConcurrentHashMap<>();
        AtomicInteger violations = new AtomicInteger();

        race(THREADS + 1, i -> {
            for (int n = 0; n < 3000; n++) {
                if (i == THREADS) {
                    if (n % 50 == 0) q.reset();
                    Thread.yield();
                    continue;
                }
                long ticket = q.request(n % 3 == 0 ? null : i * 10_000 + n);
                if (ticket == ResolverRefreshQueue.NO_WORKER) continue;
                workers.execute(() -> {
                    while (q.next(ticket) != null) {
                        AtomicInteger active = probing.computeIfAbsent(ticket, k -> new AtomicInteger());
                        if (active.incrementAndGet() > 1) violations.incrementAndGet();
                        Thread.yield();
                        active.decrementAndGet();
                    }
                });
            }
        });
        workers.shutdown();
        assertTrue(workers.awaitTermination(30, TimeUnit.SECONDS));

        assertEquals("two probes ran for the same session", 0, violations.get());
        long last = q.request(-1);
        assertNotEquals(ResolverRefreshQueue.NO_WORKER, last);
        assertEquals(Integer.valueOf(-1), q.next(last).preferred);
        assertNull(q.next(last));
    }

    // ----------------------------------------------------------------- bounded DNS pool

    /** A burst while every worker is stuck must be rejected at once, never queued without bound. */
    @Test public void dnsWorkPoolRejectsBurstBeyondWorkersAndQueue() throws Exception {
        int threads = 4, maxPending = 8;
        ThreadPoolExecutor pool = DnsWorkPool.create(threads, maxPending);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        AtomicInteger ran = new AtomicInteger();
        AtomicInteger maxQueued = new AtomicInteger();
        try {
            race(10, i -> {
                for (int n = 0; n < 50; n++) {
                    try {
                        pool.execute(() -> {
                            try { release.await(); } catch (InterruptedException ignored) {}
                            ran.incrementAndGet();
                        });
                        accepted.incrementAndGet();
                    } catch (RejectedExecutionException busy) {
                        rejected.incrementAndGet();  // the service answers SERVFAIL here
                    }
                    maxQueued.accumulateAndGet(pool.getQueue().size(), Math::max);
                }
            });
            assertEquals(threads + maxPending, accepted.get());
            assertEquals(500 - threads - maxPending, rejected.get());
            assertTrue(maxQueued.get() <= maxPending);
        } finally {
            release.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
        assertEquals(accepted.get(), ran.get());
    }

    // ----------------------------------------------------------------- cache commit

    /**
     * Stopping the VPN cancels an in-flight refresh. Whatever the timing, the cache
     * must hold either the previous good list or the complete new one, and a cancel
     * that wins the race must keep the previous list.
     */
    @Test public void cancelDuringCommitKeepsAWholeCacheFile() throws Exception {
        String oldList = "0.0.0.0 old.example\n";
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 2000; i++) big.append("0.0.0.0 new").append(i).append(".example\n");
        String newList = big.toString();
        File dir = tmp.newFolder("cache");
        File cache = new File(dir, "blocklist.txt");
        int kept = 0, replaced = 0;
        for (int round = 0; round < 300; round++) {
            Files.write(cache.toPath(), oldList.getBytes(StandardCharsets.UTF_8));
            File staged = BlocklistCacheFiles.newStagingFile(cache);
            Files.write(staged.toPath(), newList.getBytes(StandardCharsets.UTF_8));
            AtomicBoolean allowed = new AtomicBoolean(true);
            AtomicBoolean cancelled = new AtomicBoolean();
            CountDownLatch go = new CountDownLatch(1);
            Thread stopper = new Thread(() -> {
                try { go.await(); } catch (InterruptedException ignored) {}
                allowed.set(false);
            });
            stopper.start();
            go.countDown();
            try {
                BlocklistCacheFiles.commit(staged, cache, allowed::get);
            } catch (InterruptedIOException cancel) {
                cancelled.set(true);
            }
            stopper.join();

            String now = new String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8);
            assertTrue("partial cache after round " + round,
                    now.equals(oldList) || now.equals(newList));
            if (cancelled.get()) {
                assertEquals(oldList, now);
                kept++;
                assertTrue(staged.delete());     // the caller removes the staging file
            } else {
                assertEquals(newList, now);
                replaced++;
            }
        }
        assertEquals(300, kept + replaced);
        File[] left = dir.listFiles();
        assertEquals("staging files left behind", 1, left == null ? 0 : left.length);
    }

    // ----------------------------------------------------------------- shared session state

    @Test public void responseCacheStaysBoundedUnderConcurrentAccess() throws Exception {
        DnsResponseCache cache = new DnsResponseCache();
        race(THREADS, i -> {
            for (int n = 0; n < 2000; n++) {
                byte[] query = DnsPacket.buildQuery("h" + (n % 400) + ".t" + i + ".example", n & 0xffff);
                if (n % 3 == 0) cache.put(query, DnsResponseCacheTest.answer(query, 30), n);
                else cache.get(query, n);
                if (i == 0 && n % 500 == 0) cache.clear();   // network change
            }
        });
        assertTrue(cache.size() <= DnsResponseCache.LIMIT);
    }

    @Test public void historyStaysBoundedWhileSearchedAndCleared() throws Exception {
        DnsHistory history = new DnsHistory(512);
        race(THREADS, i -> {
            for (int n = 0; n < 3000; n++) {
                switch (i % 4) {
                    case 0: case 1: history.add("d" + n + ".t" + i + ".example", n % 5 == 0, n); break;
                    case 2: history.search("example", DnsHistory.Filter.BLOCKED, 50);
                            history.topBlocked(10); break;
                    default: if (n % 300 == 0) history.clear();
                             if (n % 700 == 0) history.setRecordingEnabled(n % 1400 != 0);
                }
            }
        });
        assertTrue(history.size() <= 512);
    }

    @Test public void temporaryAllowlistStaysBounded() throws Exception {
        TemporaryDomainAllowlist allow = new TemporaryDomainAllowlist();
        race(THREADS, i -> {
            for (int n = 0; n < 1000; n++) {
                allow.grant("a" + n + ".t" + i + ".example", 60_000, n);
                allow.isAllowed("a" + (n / 2) + ".t" + i + ".example", n);
            }
        });
        assertTrue(allow.activeCount(0) <= TemporaryDomainAllowlist.MAX_ENTRIES);
    }

    /** A SYN flood from many apps at once, with the 1-second timer running. */
    @Test public void tcpTunnelFlowTableStaysBoundedUnderSynFlood() throws Exception {
        DnsTcpTunnel tunnel = new DnsTcpTunnel();
        race(THREADS, i -> {
            for (int n = 0; n < 400; n++) {
                if (i == 0) { tunnel.tick(1000L + n); continue; }
                byte[] syn = DnsTcpTunnelTest.client(n % 2 == 0 ? 4 : 6,
                        20_000 + i * 1000 + n, 1000, 0, DnsTcpTunnelPacket.SYN, new byte[0]);
                tunnel.receive(syn, syn.length, 1000L + n);
                assertTrue(tunnel.activeFlows() <= DnsTcpTunnel.MAX_FLOWS);
            }
        });
        assertTrue(tunnel.activeFlows() <= DnsTcpTunnel.MAX_FLOWS);
    }
}
