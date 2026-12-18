package com.example.adblocker;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The DNS forwarding pool: a fixed number of workers and a bounded wait queue.
 * When both are full, execute() throws RejectedExecutionException at once and the
 * caller answers SERVFAIL, so slow or unreachable DNS can never grow memory.
 */
final class DnsWorkPool {
    private DnsWorkPool() {}

    static ThreadPoolExecutor create(int threads, int maxPending) {
        return new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(maxPending), new ThreadPoolExecutor.AbortPolicy());
    }
}
