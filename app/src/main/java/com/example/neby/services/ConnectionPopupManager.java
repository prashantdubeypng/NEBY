package com.example.neby.services;

import android.app.Activity;
import android.util.Log;

import androidx.appcompat.app.AlertDialog;

import java.lang.ref.WeakReference;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shows the incoming TCP connect popup on top of whichever activity is currently visible.
 */
public final class ConnectionPopupManager implements TcpConnection.ConnectionListener {

    private static final String TAG = "ConnectionPopup";

    private static final class PendingPopup {
        final TcpConnection.ConnectionRequest request;
        final TcpConnection.DecisionHandler decisionHandler;

        PendingPopup(TcpConnection.ConnectionRequest request, TcpConnection.DecisionHandler decisionHandler) {
            this.request = request;
            this.decisionHandler = decisionHandler;
        }
    }

    private final Queue<PendingPopup> queue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean dialogShowing = new AtomicBoolean(false);
    private volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);

    public void setCurrentActivity(Activity activity) {
        currentActivity = new WeakReference<>(activity);
        drainQueue();
    }

    public void clearCurrentActivity(Activity activity) {
        Activity current = currentActivity.get();
        if (current == activity) {
            currentActivity = new WeakReference<>(null);
        }
    }

    public void drainQueue() {
        if (dialogShowing.get()) {
            return;
        }

        Activity activity = currentActivity.get();
        if (activity == null || activity.isFinishing()) {
            return;
        }

        PendingPopup popup = queue.poll();
        if (popup != null) {
            showPopup(activity, popup);
        }
    }

    @Override
    public void onIncomingRequest(TcpConnection.ConnectionRequest request, TcpConnection.DecisionHandler decisionHandler) {
        PendingPopup popup = new PendingPopup(request, decisionHandler);
        queue.offer(popup);
        drainQueue();
    }

    @Override
    public void onConnectionEstablished(TcpConnection.ActiveConnection connection) {
        Log.d(TAG, "Connection established with " + (connection != null && connection.getPeer() != null ? connection.getPeer().displayName() : "unknown"));
    }

    @Override
    public void onConnectionRejected(TcpConnection.ConnectionRequest request, String reason) {
        Log.d(TAG, "Connection rejected for " + (request == null ? "unknown" : request.displayName()) + ": " + reason);
    }

    @Override
    public void onConnectionClosed(String requestId, String peerUserId) {
        Log.d(TAG, "Connection closed: requestId=" + requestId + ", peerUserId=" + peerUserId);
    }

    @Override
    public void onStatusChanged(String message) {
        Log.d(TAG, message);
    }

    @Override
    public void onError(Exception e) {
        Log.e(TAG, "TCP connection error", e);
    }

    private void showPopup(Activity activity, PendingPopup popup) {
        if (activity == null || activity.isFinishing()) {
            queue.offer(popup);
            return;
        }

        dialogShowing.set(true);
        activity.runOnUiThread(() -> {
            Activity current = currentActivity.get();
            if (current == null || current.isFinishing()) {
                dialogShowing.set(false);
                queue.offer(popup);
                return;
            }

            String requesterName = popup.request == null ? "Unknown" : popup.request.displayName();
            String requesterDevice = popup.request == null || popup.request.requester == null ? "Unknown" : safe(popup.request.requester.deviceName);
            String requesterIp = popup.request == null || popup.request.requester == null ? "Unknown" : safe(popup.request.requester.ip);

            new AlertDialog.Builder(current)
                    .setTitle("Incoming connection request")
                    .setMessage(requesterName + " is requesting to connect with you.\n\nDevice: "
                            + requesterDevice + "\nIP: " + requesterIp)
                    .setCancelable(false)
                    .setPositiveButton("Accept", (dialog, which) -> {
                        try {
                            if (popup.decisionHandler != null) {
                                popup.decisionHandler.accept();
                            }
                        } finally {
                            dialogShowing.set(false);
                            drainQueue();
                        }
                    })
                    .setNegativeButton("Decline", (dialog, which) -> {
                        try {
                            if (popup.decisionHandler != null) {
                                popup.decisionHandler.decline();
                            }
                        } finally {
                            dialogShowing.set(false);
                            drainQueue();
                        }
                    })
                    .setOnCancelListener(dialog -> {
                        try {
                            if (popup.decisionHandler != null) {
                                popup.decisionHandler.decline();
                            }
                        } finally {
                            dialogShowing.set(false);
                            drainQueue();
                        }
                    })
                    .show();
        });
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "Unknown" : value.trim();
    }
}


