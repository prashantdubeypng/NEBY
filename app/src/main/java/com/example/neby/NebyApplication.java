package com.example.neby;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;

import com.example.neby.data.local.CleanupOldChatsWorker;
import com.example.neby.services.ConnectionPopupManager;
import com.example.neby.services.FileTransferPopupManager;
import com.example.neby.services.FileTransferService;
import com.example.neby.services.TcpConnection;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App-wide entry point so incoming TCP requests can show a popup from any visible screen.
 */
public class NebyApplication extends Application {

    private static final String CHAT_ACTIVITY_CLASS = "com.example.neby.services.ChatActivity";
    private static final String EXTRA_PEER_USER_ID = "extra_peer_user_id";
    private static final String EXTRA_PEER_USERNAME = "extra_peer_username";
    private static final String EXTRA_PEER_DEVICE_NAME = "extra_peer_device_name";
    private static final String EXTRA_PEER_IP = "extra_peer_ip";
    private static final String EXTRA_PEER_TCP_PORT = "extra_peer_tcp_port";
    private static final String EXTRA_CONVERSATION_ID = "extra_conversation_id";

    private ConnectionPopupManager popupManager;
    private FileTransferPopupManager filePopupManager;
    private TcpConnection tcpConnection;
    private FileTransferService fileTransferService;
    private CleanupOldChatsWorker chatCleanupService;
    private final ExecutorService serviceExecutor = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate() {
        super.onCreate();

        popupManager = new ConnectionPopupManager();
        filePopupManager = new FileTransferPopupManager();
        tcpConnection = TcpConnection.getInstance(this);
        fileTransferService = FileTransferService.getInstance(this);
        chatCleanupService = new CleanupOldChatsWorker(this);
        tcpConnection.setConnectionListener(new TcpConnection.ConnectionListener() {
            @Override
            public void onIncomingRequest(TcpConnection.ConnectionRequest request, TcpConnection.DecisionHandler decisionHandler) {
                popupManager.onIncomingRequest(request, decisionHandler);
            }

            @Override
            public void onConnectionEstablished(TcpConnection.ActiveConnection connection) {
                popupManager.onConnectionEstablished(connection);
                if (connection == null || connection.getPeer() == null) {
                    return;
                }
                Intent intent = new Intent();
                intent.setClassName(NebyApplication.this, CHAT_ACTIVITY_CLASS);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                intent.putExtra(EXTRA_PEER_USER_ID, connection.getPeer().userId);
                intent.putExtra(EXTRA_PEER_USERNAME, connection.getPeer().username);
                intent.putExtra(EXTRA_PEER_DEVICE_NAME, connection.getPeer().deviceName);
                intent.putExtra(EXTRA_PEER_IP, connection.getPeer().ip);
                intent.putExtra(EXTRA_PEER_TCP_PORT, connection.getPeer().tcpPort);
                intent.putExtra(EXTRA_CONVERSATION_ID, connection.getConversationId());
                startActivity(intent);
            }

            @Override
            public void onConnectionRejected(TcpConnection.ConnectionRequest request, String reason) {
                popupManager.onConnectionRejected(request, reason);
            }

            @Override
            public void onConnectionClosed(String requestId, String peerUserId) {
                popupManager.onConnectionClosed(requestId, peerUserId);
            }

            @Override
            public void onStatusChanged(String message) {
                popupManager.onStatusChanged(message);
            }

            @Override
            public void onError(Exception e) {
                popupManager.onError(e);
            }
        });
        fileTransferService.setTransferListener(filePopupManager);

        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(@NonNull Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                popupManager.setCurrentActivity(activity);
                filePopupManager.setCurrentActivity(activity);
                serviceExecutor.execute(() -> {
                    tcpConnection.ensureListening();
                    fileTransferService.ensureListening();
                });
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
                popupManager.clearCurrentActivity(activity);
                filePopupManager.clearCurrentActivity(activity);
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                popupManager.clearCurrentActivity(activity);
                filePopupManager.clearCurrentActivity(activity);
            }
        });

        serviceExecutor.execute(() -> {
            tcpConnection.ensureListening();
            fileTransferService.ensureListening();
        });
        chatCleanupService.start();
    }
}


