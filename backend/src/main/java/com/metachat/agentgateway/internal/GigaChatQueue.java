package com.metachat.agentgateway.internal;

import com.metachat.shared.MetachatProperties;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Очередь к GigaChat (§9.3): семафор оплаченных потоков, per-user concurrent limit,
 * лок per-thread (один thread_id — один активный ход). Очередь стоит ДО runtime.
 */
@Component
public class GigaChatQueue {

    private final Semaphore streams;
    private final AtomicInteger waiting = new AtomicInteger();
    private final Map<String, AtomicInteger> perUser = new ConcurrentHashMap<>();
    private final Map<String, ThreadGate> threadLocks = new ConcurrentHashMap<>();

    /** Лок диалога + счётчик активных холдов: запись удаляется атомарно, когда холдов не осталось. */
    private static final class ThreadGate {
        final ReentrantLock lock = new ReentrantLock();
        int holds;
    }

    public GigaChatQueue(MetachatProperties props) {
        this.streams = new Semaphore(Math.max(1, props.gigachat().streams()), true);
    }

    public int waitingCount() {
        return waiting.get();
    }

    /**
     * Лок диалога: параллельные ходы в один thread портят состояние (pitfall 14).
     * compute атомарен по ключу: захват и создание записи неразделимы, поэтому два хода не получат
     * разные локи одного id. Запись живёт только пока есть активный холд — иначе карта росла бы вечно.
     */
    public boolean tryLockThread(String threadId) {
        boolean[] acquired = {false};
        threadLocks.compute(threadId, (k, existing) -> {
            ThreadGate gate = existing != null ? existing : new ThreadGate();
            if (gate.lock.tryLock()) {
                gate.holds++;
                acquired[0] = true;
                return gate;
            }
            return existing;
        });
        return acquired[0];
    }

    public void unlockThread(String threadId) {
        threadLocks.computeIfPresent(threadId, (k, gate) -> {
            if (gate.lock.isHeldByCurrentThread()) {
                gate.lock.unlock();
                gate.holds--;
            }
            return gate.holds == 0 ? null : gate;
        });
    }

    public boolean tryAcquireUser(String userId, int maxConcurrent) {
        AtomicInteger count = perUser.computeIfAbsent(userId, k -> new AtomicInteger());
        while (true) {
            int current = count.get();
            if (current >= maxConcurrent) {
                return false;
            }
            if (count.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    public void releaseUser(String userId) {
        perUser.computeIfPresent(userId, (k, v) -> {
            v.decrementAndGet();
            return v;
        });
    }

    /** Блокирующее занятие слота потока GigaChat; позиция ожидания — для event: queued. */
    public void acquireStream() throws InterruptedException {
        waiting.incrementAndGet();
        try {
            streams.acquire();
        } finally {
            waiting.decrementAndGet();
        }
    }

    public void releaseStream() {
        streams.release();
    }
}