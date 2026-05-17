package com.example.neby.services;

/**
 * Represents a device discovered over UDP on the local Wi-Fi LAN.
 * That is only to convert into from the incoming devices packets, using the GSON library.
 */
public class PeerDevice {

    public String userId;
    public String username;
    public String deviceName;
    public String ip;
    public int tcpPort;
    public int filePort;
    public String ssid;
    public String gatewayIp;
    public String subnetMask;
    public long lastSeen;
    public String sourceAddress;

    public String peerKey() {
        return ConversationIdentity.buildConversationId(userId, ip, tcpPort);
    }
}

