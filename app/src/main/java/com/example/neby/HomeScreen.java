package com.example.neby;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.example.neby.services.CheckConnection;
import com.example.neby.services.DeviceInfo;
import com.example.neby.services.RouterInfo;

/**
 * HomeScreen — displays local device and network information.
 * No backend/Redis. Data is shown locally only.
 * UDP discovery for P2P connections is planned for future.
 */
public class HomeScreen extends AppCompatActivity implements CheckConnection.NetworkConnectivityListener {

    private static final String TAG = "HomeScreen";
    private static final int PERMISSION_REQUEST_LOCATION = 1001;

    private CheckConnection checkConnection;
    private RouterInfo routerInfo;
    private DeviceInfo deviceInfo;

    private TextView tvConnectionStatus;
    private TextView tvNetworkType;
    private TextView tvRouterInfo;
    private TextView tvDeviceInfo;

    @Override
    public void onNetworkConnected() {
        if (tvConnectionStatus != null) {
            tvConnectionStatus.setText("🟢 Connected to Internet");
        }
        updateAllInfo();
    }

    @Override
    public void onNetworkDisconnected() {
        if (tvConnectionStatus != null) {
            tvConnectionStatus.setText("🔴 Disconnected from Internet");
        }
        updateAllInfo();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.user_home_screen);

        // Initialize helpers
        checkConnection = new CheckConnection(this, this);
        routerInfo = new RouterInfo(this);
        deviceInfo = new DeviceInfo(this);

        // Bind views
        tvConnectionStatus = findViewById(R.id.network);
        tvNetworkType = findViewById(R.id.networktype);
        tvRouterInfo = findViewById(R.id.layout);
        tvDeviceInfo = findViewById(R.id.devicesContainer);

        // Request location permission (required for SSID on Android 6+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                Log.d(TAG, "Requesting location permission for SSID access");
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                        PERMISSION_REQUEST_LOCATION);
            } else {
                Log.d(TAG, "Location permission already granted");
            }
        }

        // Initial display
        updateAllInfo();

        // Start monitoring network changes
        checkConnection.startMonitoring();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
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
    }

    private void updateConnectionStatus() {
        if (checkConnection.isNetworkConnected()) {
            if (tvConnectionStatus != null) {
                tvConnectionStatus.setText("🟢 Connected to Internet");
            }
        } else {
            if (tvConnectionStatus != null) {
                tvConnectionStatus.setText("🔴 Disconnected from Internet");
            }
        }
    }

    private void updateNetworkType() {
        String type = checkConnection.getActiveNetworkType();
        if (tvNetworkType != null) {
            tvNetworkType.setText("Network Type: " + type);
        }
    }

    private void updateRouterInfo() {
        if (checkConnection.isWifiConnected()) {
            RouterInfo.RouterDetails details = routerInfo.getRouterDetails();
            if (tvRouterInfo != null) {
                tvRouterInfo.setText(
                        "📶 WiFi Router Info:\n" +
                        "  SSID: " + details.ssid +
                        "\n  Gateway: " + details.gatewayIP +
                        "\n  Subnet: " + details.subnet +
                        "\n  Prefix: /" + details.prefixLength
                );
            }
        } else {
            if (tvRouterInfo != null) {
                tvRouterInfo.setText("📶 WiFi: Not Connected");
            }
        }
    }

    private void updateDeviceInfo() {
        String username = UserPrefs.getUsername(this);
        String userId = UserPrefs.getUserId(this);

        DeviceInfo.DeviceDetails deviceDetails = deviceInfo.getDeviceDetails();
        String ipAddress = deviceDetails.ipAddress;
        String macAddress = deviceDetails.macAddress;

        if (tvDeviceInfo != null) {
            tvDeviceInfo.setText(
                    "📱 Your Device:\n" +
                    "  User ID: " + userId + "\n" +
                    "  Username: " + username + "\n" +
                    "  IP Address: " + ipAddress + "\n" +
                    "  MAC Address: " + macAddress
            );
        }

        Log.d(TAG, "Device Info - ID: " + userId + " | Username: " + username +
              " | IP: " + ipAddress + " | MAC: " + macAddress);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (checkConnection != null) {
            checkConnection.stopMonitoring();
        }
    }
}