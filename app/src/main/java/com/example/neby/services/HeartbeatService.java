package com.example.neby.services;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class HeartbeatService extends Service {

    private static final String TAG = "HeartbeatService";
    private static final long HEARTBEAT_INTERVAL = 30 * 1000; // 30 seconds

    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> scheduledFuture;
    private GAConnectedU gaConnectedU;

    @Override
    public void onCreate() {
        super.onCreate();
        // Use a background scheduled executor for heartbeat tasks
        scheduler = Executors.newSingleThreadScheduledExecutor();
        gaConnectedU = new GAConnectedU(this, "http://192.168.1.50:3000"); // Replace with your backend URL
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "Heartbeat service started");
        startHeartbeat();
        return START_STICKY;
    }

    private void startHeartbeat() {
        // Schedule heartbeat to run immediately and then at fixed delay (non-blocking)
        // Using scheduleWithFixedDelay to avoid cached process issues
        scheduledFuture = scheduler.scheduleWithFixedDelay(() -> {
            // Use async heartbeat to avoid blocking threads
            gaConnectedU.sendHeartbeatAsync(new GAConnectedU.NetworkCallback() {
                @Override
                public void onSuccess(String response) {
                    Log.d(TAG, "Heartbeat sent successfully");
                }

                @Override
                public void onFailure(Exception e) {
                    Log.e(TAG, "Heartbeat failed", e);
                }
            });
        }, 0, HEARTBEAT_INTERVAL, TimeUnit.MILLISECONDS);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (scheduledFuture != null) {
            scheduledFuture.cancel(true);
        }
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdownNow();
        }
        Log.d(TAG, "Heartbeat service stopped");
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}