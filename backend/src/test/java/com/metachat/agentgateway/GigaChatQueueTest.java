package com.metachat.agentgateway;

import com.metachat.agentgateway.internal.GigaChatQueue;
import com.metachat.shared.MetachatProperties;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/** Очередь §9.3: один активный ход на диалог (pitfall 14) и per-user concurrent limit. */
class GigaChatQueueTest {

    private GigaChatQueue queue() {
        MetachatProperties props = new MetachatProperties(
                new MetachatProperties.Security("mock"),
                "test-token",
                new MetachatProperties.Runtime("http://runtime", "ws"),
                new MetachatProperties.GigaChat(1, false, "GigaChat-2-Lite",
                        "http://giga", "http://auth", "GIGACHAT_API_PERS", "GIGACHAT_CREDENTIALS"),
                new MetachatProperties.Quota(200000, 3000000, 2, 60000),
                new MetachatProperties.Artifacts("data/artifacts"),
                new MetachatProperties.Cors("http://localhost:5173"));
        return new GigaChatQueue(props);
    }

    @Test
    void threadLockSerializesConcurrentRuns() throws InterruptedException {
        GigaChatQueue q = queue();
        assertThat(q.tryLockThread("dlg-1")).isTrue();
        // Другой поток не может захватить тот же диалог, пока ход активен.
        AtomicBoolean otherAcquired = new AtomicBoolean(true);
        Thread t = new Thread(() -> otherAcquired.set(q.tryLockThread("dlg-1")));
        t.start();
        t.join();
        assertThat(otherAcquired.get()).isFalse();
        q.unlockThread("dlg-1");
        // После освобождения диалог снова доступен.
        assertThat(q.tryLockThread("dlg-1")).isTrue();
        q.unlockThread("dlg-1");
    }

    @Test
    void perUserConcurrentLimitEnforced() {
        GigaChatQueue q = queue();
        assertThat(q.tryAcquireUser("u-1", 2)).isTrue();
        assertThat(q.tryAcquireUser("u-1", 2)).isTrue();
        assertThat(q.tryAcquireUser("u-1", 2)).isFalse(); // лимит 2 исчерпан
        q.releaseUser("u-1");
        assertThat(q.tryAcquireUser("u-1", 2)).isTrue();
    }
}