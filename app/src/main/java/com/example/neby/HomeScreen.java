package com.example.neby;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.example.neby.services.CheckConnection;
import com.example.neby.services.DeviceInfo;
import com.example.neby.services.ConversationListActivity;
import com.example.neby.services.PeerDevice;
import com.example.neby.services.TcpConnection;
import com.example.neby.services.UdpDiscoveryService;
import com.example.neby.services.RouterInfo;
import com.google.android.material.button.MaterialButton;

public class HomeScreen extends AppCompatActivity implements CheckConnection.NetworkConnectivityListener {

    private static final String TAG = "HomeScreen";
    private static final int PERMISSION_REQUEST_LOCATION = 1001;

    private CheckConnection checkConnection;
    private RouterInfo routerInfo;
    private DeviceInfo deviceInfo;
    private UdpDiscoveryService udpDiscoveryService;
    private TcpConnection tcpConnection;

    private TextView tvConnectionStatus;
    private TextView tvNetworkType;
    private TextView tvRouterInfo;
    private TextView tvDeviceInfo;
    private MaterialButton buttonOpenChats;
    private LinearLayout peersContainer;

    @Override
    public void onNetworkConnected() {
        if (tvConnectionStatus != null) {
            tvConnectionStatus.setText(R.string.connected_to_internet);
        }
        updateAllInfo();
    }

    @Override
    public void onNetworkDisconnected() {
        if (tvConnectionStatus != null) {
            tvConnectionStatus.setText(R.string.disconnected_from_internet);
        }
        updateAllInfo();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.user_home_screen);

        checkConnection = new CheckConnection(this, this);
        routerInfo = new RouterInfo(this);
        deviceInfo = new DeviceInfo(this);
        tcpConnection = TcpConnection.getInstance(this);
        udpDiscoveryService = new UdpDiscoveryService(this, new UdpDiscoveryService.DiscoveryListener() {
            @Override
            public void onPeersChanged(final java.util.List<PeerDevice> peers) {
                runOnUiThread(() -> renderPeers(peers));
            }

            @Override
            public void onStatusChanged(String message) {
                Log.d(TAG, message);
            }

            @Override
            public void onError(Exception e) {
                Log.e(TAG, "UDP discovery error", e);
            }
        });

        tvConnectionStatus = findViewById(R.id.network);
        tvNetworkType = findViewById(R.id.networktype);
        tvRouterInfo = findViewById(R.id.layout);
        tvDeviceInfo = findViewById(R.id.devicesContainer);
        buttonOpenChats = findViewById(R.id.buttonOpenChats);
        peersContainer = findViewById(R.id.peersContainer);

        if (buttonOpenChats != null) {
            buttonOpenChats.setOnClickListener(v -> startActivity(new Intent(this, ConversationListActivity.class)));
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            Log.d(TAG, "Requesting location permission for SSID access");
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    PERMISSION_REQUEST_LOCATION);
        } else {
            Log.d(TAG, "Location permission already granted");
        }

        updateAllInfo();
        checkConnection.startMonitoring();

        startUdpDiscoveryIfNeeded();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_LOCATION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Log.d(TAG, "Location permission granted — refreshing WiFi info");
                updateRouterInfo();
            } else {
                Log.d(TAG, "Location permission denied — SSID may not be available");
            }
        }
    }

    private void updateAllInfo() {
        updateConnectionStatus();
        updateNetworkType();
        updateRouterInfo();
        updateDeviceInfo();
        startUdpDiscoveryIfNeeded();
    }

    private void updateConnectionStatus() {
        if (checkConnection.isNetworkConnected()) {
            if (tvConnectionStatus != null) {
                tvConnectionStatus.setText(R.string.connected_to_internet);
            }
        } else {
            if (tvConnectionStatus != null) {
                tvConnectionStatus.setText(R.string.disconnected_from_internet);
            }
        }
    }

    private void updateNetworkType() {
        String type = checkConnection.getActiveNetworkType();
        if (tvNetworkType != null) {
            tvNetworkType.setText(getString(R.string.network_type_format, type));
        }
    }

    private void updateRouterInfo() {
        if (checkConnection.isWifiConnected()) {
            RouterInfo.RouterDetails details = routerInfo.getRouterDetails();
            if (tvRouterInfo != null) {
                tvRouterInfo.setText(getString(
                        R.string.wifi_router_info_format,
                        details.ssid,
                        details.gatewayIP,
                        details.subnet,
                        details.prefixLength));
            }
        } else {
            if (tvRouterInfo != null) {
                tvRouterInfo.setText(R.string.wifi_not_connected);
            }
        }
    }

    private void updateDeviceInfo() {
        String username = UserPrefs.getUsername(this);
        String userId = UserPrefs.getUserId(this);

        DeviceInfo.DeviceDetails deviceDetails = deviceInfo.getDeviceDetails();
        String ipAddress = deviceDetails.ipAddress;
        String macAddress = deviceDetails.macAddress;
        int textPort = udpDiscoveryService != null ? udpDiscoveryService.getLocalTcpPort() : UdpDiscoveryService.DEFAULT_TCP_PORT;
        int filePort = udpDiscoveryService != null ? udpDiscoveryService.getLocalFilePort() : UdpDiscoveryService.DEFAULT_FILE_PORT;

        if (tvDeviceInfo != null) {
            tvDeviceInfo.setText(getString(
                    R.string.your_device_info_format,
                    userId,
                    username,
                    ipAddress,
                    macAddress,
                    textPort,
                    filePort));
        }

        Log.d(TAG, "Device Info - ID: " + userId + " | Username: " + username +
              " | IP: " + ipAddress + " | MAC: " + macAddress + " | Text: " + textPort + " | File: " + filePort);
    }

    private void startUdpDiscoveryIfNeeded() {
        if (udpDiscoveryService == null) {
            return;
        }

        if (checkConnection.isWifiConnected()) {
            udpDiscoveryService.start();
        } else {
            udpDiscoveryService.stop();
            renderPeers(java.util.Collections.emptyList());
        }
    }

    private void renderPeers(java.util.List<PeerDevice> peers) {
        if (peersContainer == null) {
            return;
        }

        peersContainer.removeAllViews();

        if (peers == null || peers.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.no_peers_discovered);
            empty.setTextSize(13f);
            peersContainer.addView(empty);
            return;
        }

        for (PeerDevice peer : peers) {
            final PeerDevice targetPeer = peer;
            TextView view = new TextView(this);
            view.setText(getString(
                    R.string.peer_card_format,
                    safe(peer.username),
                    safe(peer.userId),
                    safe(peer.deviceName),
                    safe(peer.ip),
                    peer.tcpPort,
                    peer.filePort,
                    safe(peer.ssid)));
            view.setTextSize(13f);
            view.setPadding(16, 16, 16, 16);
            view.setBackgroundResource(android.R.drawable.dialog_holo_light_frame);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.setMargins(0, 8, 0, 8);
            view.setLayoutParams(params);
            view.setOnClickListener(v -> {
                if (tcpConnection != null) {
                    tcpConnection.requestConnection(targetPeer);
                    android.widget.Toast.makeText(this,
                            "Connection request sent to " + safe(targetPeer.username),
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            peersContainer.addView(view);
        }
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "Unknown" : value;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (checkConnection != null) {
            checkConnection.stopMonitoring();
        }
        if (udpDiscoveryService != null) {
            udpDiscoveryService.stop();
        }
    }
}