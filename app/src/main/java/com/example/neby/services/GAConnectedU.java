package com.example.neby.services;

import android.content.Context;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Iterator;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class GAConnectedU {

    private static final String TAG = "GAConnectedU";
    private final DeviceInfo deviceInfo;
    private final RouterInfo routerInfo;
    private final String backendUrl;
    private final OkHttpClient httpClient;
    private final Gson gson;
    private String currentRouterId;

    public static class ConnectedDevice {
        @SerializedName("ip")
        public String ip;
        @SerializedName("username")
        public String username;
        @SerializedName("device_name")
        public String deviceName;
        @SerializedName("gateway_ip")
        public String gatewayIp;
        @SerializedName("subnet_cidr")
        public String subnetCidr;
        @SerializedName("ssid")
        public String ssid;
        @SerializedName("joined_at")
        public String joinedAt;
        @SerializedName("last_seen")
        public String lastSeen;
        @SerializedName("status")
        public String status;

        public ConnectedDevice(String ip, String username, String deviceName,
                               String gatewayIp, String subnetCidr, String ssid) {
            this.ip = ip;
            this.username = username;
            this.deviceName = deviceName;
            this.gatewayIp = gatewayIp;
            this.subnetCidr = subnetCidr;
            this.ssid = ssid;
            this.status = "online";
        }
    }

    public GAConnectedU(Context context, String backendUrl) {
        this.deviceInfo = new DeviceInfo(context);
        this.routerInfo = new RouterInfo(context);
        this.backendUrl = backendUrl;
        this.httpClient = new OkHttpClient();
        this.gson = new Gson();
    }

    /**
     * Join the device to the network (call on app start or WiFi connect)
     */
    public boolean joinNetwork(String username, String deviceName) {
        try {
            if (!routerInfo.isWifiConnected()) {
                Log.e(TAG, "Not connected to Wi‑Fi");
                return false;
            }

            RouterInfo.RouterDetails routerDetails = routerInfo.getRouterDetails();
            DeviceInfo.DeviceDetails deviceDetails = deviceInfo.getDeviceDetails();

            // Calculate subnet CIDR (simple assumption for now)
            String subnetCidr = calculateSubnetCidr(routerDetails.subnet);

            ConnectedDevice device = new ConnectedDevice(
                    deviceDetails.ipAddress,
                    username,
                    deviceName,
                    routerDetails.gatewayIP,
                    subnetCidr,
                    routerDetails.ssid
            );

            JSONObject payload = new JSONObject();
            payload.put("ip", device.ip);
            payload.put("username", device.username);
            payload.put("device_name", device.deviceName);
            payload.put("gateway_ip", device.gatewayIp);
            payload.put("subnet_cidr", device.subnetCidr);
            payload.put("ssid", device.ssid);

            String response = sendPostRequest("/device/join", payload.toString());
            if (response != null) {
                try {
                    JSONObject jsonResponse = new JSONObject(response);
                    currentRouterId = jsonResponse.optString("router_id");
                    Log.d(TAG, "Device joined successfully. Router ID: " + currentRouterId);
                    return true;
                } catch (JSONException e) {
                    Log.e(TAG, "Error parsing join response", e);
                }
            }

        } catch (JSONException e) {
            Log.e(TAG, "Error creating join payload", e);
        }
        return false;
    }

    /**
     * Leave network (call on app close or WiFi disconnect)
     */
    public boolean leaveNetwork() {
        try {
            if (!routerInfo.isWifiConnected()) {
                Log.e(TAG, "Not connected to Wi‑Fi");
                return false;
            }

            RouterInfo.RouterDetails routerDetails = routerInfo.getRouterDetails();
            DeviceInfo.DeviceDetails deviceDetails = deviceInfo.getDeviceDetails();
            String subnetCidr = calculateSubnetCidr(routerDetails.subnet);

            JSONObject payload = new JSONObject();
            payload.put("gateway_ip", routerDetails.gatewayIP);
            payload.put("subnet_cidr", subnetCidr);
            payload.put("ssid", routerDetails.ssid);

            String response = sendPostRequest("/device/leave", payload.toString());
            if (response != null) {
                Log.d(TAG, "Device left network successfully");
                return true;
            }

        } catch (JSONException e) {
            Log.e(TAG, "Error creating leave payload", e);
        }
        return false;
    }

    /**
     * Send heartbeat every 30 seconds (call from background service)
     */
    public boolean sendHeartbeat() {
        try {
            if (!routerInfo.isWifiConnected()) {
                Log.e(TAG, "Not connected to Wi‑Fi");
                return false;
            }

            RouterInfo.RouterDetails routerDetails = routerInfo.getRouterDetails();
            DeviceInfo.DeviceDetails deviceDetails = deviceInfo.getDeviceDetails();
            String subnetCidr = calculateSubnetCidr(routerDetails.subnet);

            JSONObject payload = new JSONObject();
            payload.put("ip", deviceDetails.ipAddress);
            payload.put("gateway_ip", routerDetails.gatewayIP);
            payload.put("subnet_cidr", subnetCidr);
            payload.put("ssid", routerDetails.ssid);

            String response = sendPostRequest("/device/heartbeat", payload.toString());
            if (response != null) {
                Log.d(TAG, "Heartbeat sent");
                return true;
            }

        } catch (JSONException e) {
            Log.e(TAG, "Error creating heartbeat payload", e);
        }
        return false;
    }

    /**
     * Fetch all connected devices on the same router
     */
    public List<ConnectedDevice> getConnectedDevices() {
        try {
            if (!routerInfo.isWifiConnected()) {
                Log.e(TAG, "Not connected to Wi‑Fi");
                return new ArrayList<>();
            }

            RouterInfo.RouterDetails routerDetails = routerInfo.getRouterDetails();
            String subnetCidr = calculateSubnetCidr(routerDetails.subnet);

            String url = String.format(
                    "/devices/%s/%s/%s",
                    routerDetails.gatewayIP,
                    subnetCidr.replace("/", "%2F"),
                    routerDetails.ssid
            );

            String response = sendGetRequest(url);
            if (response != null) {
                JSONObject jsonResponse = new JSONObject(response);
                JSONObject devicesJson = jsonResponse.getJSONObject("devices");

                List<ConnectedDevice> devices = new ArrayList<>();
                for (Iterator<String> it = devicesJson.keys(); it.hasNext(); ) {
                    String mac = it.next();
                    String deviceJson = devicesJson.getJSONObject(mac).toString();
                    ConnectedDevice device = gson.fromJson(deviceJson, ConnectedDevice.class);
                    devices.add(device);
                }

                Log.d(TAG, "Fetched " + devices.size() + " devices");
                return devices;
            }

        } catch (Exception e) {
            Log.e(TAG, "Error fetching devices", e);
        }
        return new ArrayList<>();
    }

    /**
     * Calculate subnet CIDR from netmask (e.g., 255.255.255.0 → 24)
     */
    private String calculateSubnetCidr(String netmask) {
        try {
            String[] parts = netmask.split("\\.");
            int ip = 0;
            for (String part : parts) {
                ip = (ip << 8) + Integer.parseInt(part);
            }
            int prefixLength = Integer.bitCount(ip);
            String[] gatewayParts = routerInfo.getRouterDetails().gatewayIP.split("\\.");
            String baseIp = gatewayParts[0] + "." + gatewayParts[1] + "." + gatewayParts[2] + ".0";
            return baseIp + "/" + prefixLength;
        } catch (Exception e) {
            Log.e(TAG, "Error calculating CIDR", e);
            return "192.168.1.0/24";
        }
    }

    /**
     * Callback interface for async network responses
     */
    public interface NetworkCallback {
        void onSuccess(String response);
        void onFailure(Exception e);
    }

    private String sendPostRequest(String endpoint, String jsonData) {
        try {
            RequestBody body = RequestBody.create(
                    jsonData,
                    MediaType.get("application/json; charset=utf-8")
            );

            Request request = new Request.Builder()
                    .url(backendUrl + endpoint)
                    .post(body)
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    return response.body().string();
                } else {
                    Log.e(TAG, "POST failed: " + response.code());
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "POST request error", e);
        }
        return null;
    }

    private String sendGetRequest(String endpoint) {
        try {
            Request request = new Request.Builder()
                    .url(backendUrl + endpoint)
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    return response.body().string();
                } else {
                    Log.e(TAG, "GET failed: " + response.code());
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "GET request error", e);
        }
        return null;
    }

    /**
     * Async POST request (non-blocking)
     */
    private void sendPostRequestAsync(String endpoint, String jsonData, NetworkCallback callback) {
        try {
            RequestBody body = RequestBody.create(
                    jsonData,
                    MediaType.get("application/json; charset=utf-8")
            );

            Request request = new Request.Builder()
                    .url(backendUrl + endpoint)
                    .post(body)
                    .build();

            httpClient.newCall(request).enqueue(new okhttp3.Callback() {
                @Override
                public void onFailure(okhttp3.Call call, IOException e) {
                    Log.e(TAG, "POST request failed", e);
                    callback.onFailure(e);
                }

                @Override
                public void onResponse(okhttp3.Call call, Response response) {
                    if (response.isSuccessful() && response.body() != null) {
                        try {
                            String responseBody = response.body().string();
                            callback.onSuccess(responseBody);
                        } catch (IOException e) {
                            Log.e(TAG, "Error reading response body", e);
                            callback.onFailure(e);
                        }
                    } else {
                        Log.e(TAG, "POST failed: " + response.code());
                        callback.onFailure(new IOException("HTTP " + response.code()));
                    }
                    response.close();
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating POST request", e);
            callback.onFailure(e);
        }
    }

    /**
     * Async GET request (non-blocking)
     */
    private void sendGetRequestAsync(String endpoint, NetworkCallback callback) {
        try {
            Request request = new Request.Builder()
                    .url(backendUrl + endpoint)
                    .get()
                    .build();

            httpClient.newCall(request).enqueue(new okhttp3.Callback() {
                @Override
                public void onFailure(okhttp3.Call call, IOException e) {
                    Log.e(TAG, "GET request failed", e);
                    callback.onFailure(e);
                }

                @Override
                public void onResponse(okhttp3.Call call, Response response) {
                    if (response.isSuccessful() && response.body() != null) {
                        try {
                            String responseBody = response.body().string();
                            callback.onSuccess(responseBody);
                        } catch (IOException e) {
                            Log.e(TAG, "Error reading response body", e);
                            callback.onFailure(e);
                        }
                    } else {
                        Log.e(TAG, "GET failed: " + response.code());
                        callback.onFailure(new IOException("HTTP " + response.code()));
                    }
                    response.close();
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating GET request", e);
            callback.onFailure(e);
        }
    }

    /**
     * Send heartbeat asynchronously
     */
    public void sendHeartbeatAsync(NetworkCallback callback) {
        try {
            if (!routerInfo.isWifiConnected()) {
                Log.e(TAG, "Not connected to Wi‑Fi");
                callback.onFailure(new IOException("No Wi‑Fi connection"));
                return;
            }

            RouterInfo.RouterDetails routerDetails = routerInfo.getRouterDetails();
            DeviceInfo.DeviceDetails deviceDetails = deviceInfo.getDeviceDetails();
            String subnetCidr = calculateSubnetCidr(routerDetails.subnet);

            JSONObject payload = new JSONObject();
            payload.put("ip", deviceDetails.ipAddress);
            payload.put("gateway_ip", routerDetails.gatewayIP);
            payload.put("subnet_cidr", subnetCidr);
            payload.put("ssid", routerDetails.ssid);

            sendPostRequestAsync("/device/heartbeat", payload.toString(), callback);

        } catch (JSONException e) {
            Log.e(TAG, "Error creating heartbeat payload", e);
            callback.onFailure(e);
        }
    }

    /**
     * Fetch all connected devices asynchronously
     */
    public void getConnectedDevicesAsync(NetworkCallback callback) {
        try {
            if (!routerInfo.isWifiConnected()) {
                Log.e(TAG, "Not connected to Wi‑Fi");
                callback.onFailure(new IOException("No Wi‑Fi connection"));
                return;
            }

            RouterInfo.RouterDetails routerDetails = routerInfo.getRouterDetails();
            String subnetCidr = calculateSubnetCidr(routerDetails.subnet);

            String url = String.format(
                    "/devices/%s/%s/%s",
                    routerDetails.gatewayIP,
                    subnetCidr.replace("/", "%2F"),
                    routerDetails.ssid
            );

            sendGetRequestAsync(url, callback);

        } catch (Exception e) {
            Log.e(TAG, "Error constructing devices request", e);
            callback.onFailure(e);
        }
    }
}