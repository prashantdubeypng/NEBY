package com.example.neby.services;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.Log;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

public class DeviceInfo {

    private static final String TAG = "DeviceInfo";

    public DeviceInfo(Context context) {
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
                } catch (Exception e) {
                    Log.d(TAG, "Exception reading MAC from interface: " + e.getMessage());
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
    public String getIPAddress(boolean useIPv4) {
        try {
            Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();
            if (networkInterfaces == null) {
                Log.w(TAG, "NetworkInterface.getNetworkInterfaces() returned null");
                return "Unknown";
            }

            List<NetworkInterface> interfaces = Collections.list(networkInterfaces);
            for (NetworkInterface intf : interfaces) {
                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (!addr.isLoopbackAddress()) {
                        String sAddr = addr.getHostAddress();
                        //boolean isIPv4 = InetAddressUtils.isIPv4Address(sAddr);
                        boolean isIPv4 = sAddr != null && sAddr.indexOf(':') < 0;

                        if (useIPv4) {
                            if (isIPv4)
                                return sAddr;
                        } else {
                            if (!isIPv4) {
                                int delim = sAddr.indexOf('%'); // drop ip6 zone suffix
                                return delim<0 ? sAddr.toUpperCase() : sAddr.substring(0, delim).toUpperCase();
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "getIPAddress error", e);
        }
        return "Unknown";
    }

    /**
     * Get both MAC and IP address together.
     */
    public DeviceDetails getDeviceDetails() {
        String mac = getMacAddress();
        String ip = getIPAddress(true);
        Log.d(TAG, "Device details: MAC=" + mac + ", IP=" + ip);
        return new DeviceDetails(mac, ip);
    }
}