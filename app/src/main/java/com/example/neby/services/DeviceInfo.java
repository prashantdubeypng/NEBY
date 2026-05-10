package com.example.neby.services;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.Enumeration;

public class DeviceInfo {

    private static final String TAG = "DeviceInfo";
    private final WifiManager wifiManager;

    public DeviceInfo(Context context) {
        this.wifiManager =
                (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    public static class DeviceDetails {
        public final String macAddress;
        public final String ipAddress;

        public DeviceDetails(String macAddress, String ipAddress) {
            this.macAddress = macAddress;
            this.ipAddress = ipAddress;
        }
    }

    /**
     * Get device MAC address when connected to Wi‑Fi.
     * On Android 6+, this requires ACCESS_FINE_LOCATION permission.
     */
    @SuppressLint("MissingPermission")
    public String getMacAddress() {
        try {
            if (wifiManager != null) {
                WifiInfo wifiInfo = wifiManager.getConnectionInfo();
                if (wifiInfo != null) {
                    String mac = wifiInfo.getMacAddress();
                    if (mac != null && !mac.equalsIgnoreCase("02:00:00:00:00:00")) {
                        Log.d(TAG, "MAC from WifiInfo: " + mac);
                        return mac.toUpperCase();
                    }
                    Log.d(TAG, "MAC from WifiInfo is randomized or null, trying interface lookup");
                }
            }

            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                Log.w(TAG, "NetworkInterface.getNetworkInterfaces() returned null");
                return "Unknown";
            }

            for (NetworkInterface nif : Collections.list(interfaces)) {
                try {
                    byte[] macBytes = nif.getHardwareAddress();
                    if (macBytes == null || macBytes.length == 0) continue;
                    StringBuilder sb = new StringBuilder();
                    for (byte b : macBytes) {
                        sb.append(String.format("%02X:", b));
                    }
                    if (sb.length() > 0) sb.deleteCharAt(sb.length() - 1);
                    String mac = sb.toString();
                    if (!mac.isEmpty()) {
                        Log.d(TAG, "MAC from interface: " + mac);
                        return mac;
                    }
                } catch (Exception ignored) {
                    Log.d(TAG, "Exception reading MAC from interface: " + ignored.getMessage());
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "getMacAddress error", e);
        }
        Log.w(TAG, "Could not retrieve MAC address, returning Unknown");
        return "Unknown";
    }

    /**
     * Get the device's local IP address on the network.
     * Tries multiple strategies to find a valid IPv4 address.
     */
    public String getIpAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                Log.w(TAG, "NetworkInterface.getNetworkInterfaces() returned null");
                return "Unknown";
            }

            Log.d(TAG, "Starting IP address search...");
            for (NetworkInterface iface : Collections.list(interfaces)) {
                try {
                    if (!iface.isUp() || iface.isLoopback()) continue;

                    Log.d(TAG, "Checking interface: " + iface.getName() + " (up=" + iface.isUp() + ")");

                    Enumeration<InetAddress> addresses = iface.getInetAddresses();
                    if (addresses == null) continue;

                    for (InetAddress addr : Collections.list(addresses)) {
                        if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                            String ip = addr.getHostAddress();
                            if (ip != null && !ip.isEmpty()) {
                                Log.d(TAG, "Found valid IP: " + ip + " on interface " + iface.getName());
                                return ip;
                            }
                        }
                    }
                } catch (SocketException se) {
                    Log.d(TAG, "SocketException checking interface: " + se.getMessage());
                    continue;
                }
            }

            Log.w(TAG, "No valid IPv4 address found in any interface");
        } catch (SocketException e) {
            Log.e(TAG, "getIpAddress SocketException", e);
        } catch (Exception e) {
            Log.e(TAG, "getIpAddress unexpected error", e);
        }
        return "Unknown";
    }

    /**
     * Get both MAC and IP address together.
     */
    public DeviceDetails getDeviceDetails() {
        String mac = getMacAddress();
        String ip = getIpAddress();
        Log.d(TAG, "Device details: MAC=" + mac + ", IP=" + ip);
        return new DeviceDetails(mac, ip);
    }
}