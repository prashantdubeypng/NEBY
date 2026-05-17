package com.example.neby.data.local;

import android.content.Context;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight local cleanup scheduler that removes chat messages older than 7 days.
 */
public final class CleanupOldChatsWorker {

    public static final long RETENTION_DAYS = 7L;
    private static final long INITIAL_DELAY_HOURS = 6L;
    private static final long PERIOD_HOURS = 24L;

    private final Context appContext;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final AtomicBoolean started = new AtomicBoolean(false);

    public CleanupOldChatsWorker(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public synchronized void start() {
        if (started.getAndSet(true)) {
            return;
        }

        scheduler.scheduleAtFixedRate(this::cleanupSafely,
                INITIAL_DELAY_HOURS,
                PERIOD_HOURS,
                TimeUnit.HOURS);
        scheduler.execute(this::cleanupSafely);
    }

    public synchronized void stop() {
        if (!started.getAndSet(false)) {
            return;
        }
        scheduler.shutdownNow();
    }

    public void cleanupNow() {
        cleanupSafely();
    }

    private void cleanupSafely() {
        try {
            long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(RETENTION_DAYS);
            ChatDatabase database = ChatDatabase.getInstance(appContext);
            database.chatMessageDao().deleteOlderThan(cutoff);
        } catch (Exception ignored) {
        }
    }
}


