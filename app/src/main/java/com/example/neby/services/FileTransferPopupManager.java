package com.example.neby.services;

import android.app.Activity;
import android.util.Log;

import androidx.appcompat.app.AlertDialog;

import java.lang.ref.WeakReference;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shows incoming file/video transfer requests on the currently visible activity.
 */
public final class FileTransferPopupManager implements FileTransferService.TransferListener {

    private static final String TAG = "FileTransferPopup";

    private static final class PendingPopup {
        final FileTransferService.FileRequest request;
        final FileTransferService.DecisionHandler decisionHandler;

        PendingPopup(FileTransferService.FileRequest request, FileTransferService.DecisionHandler decisionHandler) {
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

    private void drainQueue() {
        if (dialogShowing.get()) return;
        Activity activity = currentActivity.get();
        if (activity == null || activity.isFinishing()) return;
        PendingPopup popup = queue.poll();
        if (popup != null) showPopup(activity, popup);
    }

    @Override
    public void onIncomingRequest(FileTransferService.FileRequest request, FileTransferService.DecisionHandler decisionHandler) {
        queue.offer(new PendingPopup(request, decisionHandler));
        drainQueue();
    }

    @Override
    public void onTransferStarted(FileTransferService.FileSession session) {
        Log.d(TAG, "Transfer started: " + (session == null ? "unknown" : session.getRequestId()));
    }

    @Override
    public void onTransferProgress(String requestId, long bytesTransferred, long totalBytes) {
        Log.d(TAG, "Progress " + requestId + ": " + bytesTransferred + "/" + totalBytes);
    }

    @Override
    public void onTransferCompleted(FileTransferService.FileSession session, java.io.File file) {
        Log.d(TAG, "Transfer completed: " + file);
    }

    @Override
    public void onTransferRejected(FileTransferService.FileRequest request, String reason) {
        Log.d(TAG, "Transfer rejected: " + reason);
    }

    @Override
    public void onStatusChanged(String message) {
        Log.d(TAG, message);
    }

    @Override
    public void onError(Exception e) {
        Log.e(TAG, "File transfer error", e);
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
            String fileName = popup.request == null ? "unknown" : safe(popup.request.fileName);
            String fileSize = popup.request == null ? "0" : String.valueOf(popup.request.fileSize);
            new AlertDialog.Builder(current)
                    .setTitle("Incoming file transfer")
                    .setMessage(requesterName + " wants to send a file.\n\nFile: " + fileName + "\nSize: " + fileSize + " bytes")
                    .setCancelable(false)
                    .setPositiveButton("Accept", (dialog, which) -> {
                        try {
                            if (popup.decisionHandler != null) popup.decisionHandler.accept();
                        } finally {
                            dialogShowing.set(false);
                            drainQueue();
                        }
                    })
                    .setNegativeButton("Decline", (dialog, which) -> {
                        try {
                            if (popup.decisionHandler != null) popup.decisionHandler.decline();
                        } finally {
                            dialogShowing.set(false);
                            drainQueue();
                        }
                    })
                    .setOnCancelListener(dialog -> {
                        try {
                            if (popup.decisionHandler != null) popup.decisionHandler.decline();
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

