package com.example.neby.services;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.DhcpInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.util.Log;

public class RouterInfo {

    private static final String TAG = "RouterInfo";

    public static class RouterDetails {
        public final String gatewayIP;
        public final String subnet;
        public final String ssid;
        public final int prefixLength;

        public RouterDetails(String gatewayIP, String subnet, String ssid, int prefixLength) {
            this.gatewayIP = gatewayIP;
            this.subnet = subnet;
            this.ssid = ssid;
            this.prefixLength = prefixLength;
        }
    }

    private final ConnectivityManager connectivityManager;
    private final WifiManager wifiManager;

    public RouterInfo(Context context) {
        this.connectivityManager =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.wifiManager =
                (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    public boolean isWifiConnected() {
        if (connectivityManager == null) {
            return false;
        }

        Network network = connectivityManager.getActiveNetwork();
        if (network == null) {
            return false;
        }

        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return capabilities != null &&
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    @SuppressLint("MissingPermission")
    public RouterDetails getRouterDetails() {
        Log.d(TAG, "Getting router details...");

        if (connectivityManager == null) {
            Log.w(TAG, "ConnectivityManager is null");
            return new RouterDetails("No Network", "No Network", "No Network", 0);
        }

        Network network = connectivityManager.getActiveNetwork();
        if (network == null) {
            Log.w(TAG, "Active network is null");
            return new RouterDetails("No Network", "No Network", "No Network", 0);
        }

        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        String ssid = "Unknown";

        if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            Log.d(TAG, "Device is connected to WiFi");
            Object transportInfo = capabilities.getTransportInfo();

            if (transportInfo instanceof WifiInfo) {
                WifiInfo wifiInfo = (WifiInfo) transportInfo;
                if (wifiInfo.getSSID() != null) {
                    ssid = wifiInfo.getSSID().replace("\"", "");
                    Log.d(TAG, "SSID from TransportInfo: " + ssid);
                } else {
                    Log.w(TAG, "WifiInfo.getSSID() returned null");
                }
            } else {
                Log.w(TAG, "TransportInfo is not WifiInfo: " + (transportInfo != null ? transportInfo.getClass().getName() : "null"));
            }

            // Fallback: try WifiManager.getConnectionInfo()
            if ("Unknown".equals(ssid) && wifiManager != null) {
                try {
                    WifiInfo wifiInfoFallback = wifiManager.getConnectionInfo();
                    if (wifiInfoFallback != null && wifiInfoFallback.getSSID() != null) {
                        ssid = wifiInfoFallback.getSSID().replace("\"", "");
                        Log.d(TAG, "SSID from WifiManager fallback: " + ssid);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error getting SSID from WifiManager", e);
                }
            }
        } else {
            Log.w(TAG, "Not connected to WiFi");
        }

        Log.d(TAG, "Final SSID: " + ssid);

        DhcpInfo dhcpInfo = wifiManager != null ? wifiManager.getDhcpInfo() : null;

        if (dhcpInfo == null) {
            Log.w(TAG, "DhcpInfo is null");
            return new RouterDetails("No Network", "No Network", ssid, 0);
        }

        String gatewayIP = intToIp(dhcpInfo.gateway);
        String subnet = intToIp(dhcpInfo.netmask);
        int prefixLength = Integer.bitCount(dhcpInfo.netmask);

        Log.d(TAG, "Gateway: " + gatewayIP + ", Subnet: " + subnet + ", Prefix: /" + prefixLength);

        return new RouterDetails(gatewayIP, subnet, ssid, prefixLength);
    }

    private static String intToIp(int ip) {
        return ((ip) & 0xff) + "." + ((ip >> 8) & 0xff) + "." +
                ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
    }
}