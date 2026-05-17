package com.example.neby.services;

import android.text.TextUtils;

/**
 * Builds a stable identity for one peer conversation.
 * Preferred key: peer user id. Fallback: peer ip + tcp port.
 */
public final class ConversationIdentity {

    private ConversationIdentity() {
    }

    public static String buildConversationId(String peerUserId, String peerIp, int peerTcpPort) {
        if (!TextUtils.isEmpty(peerUserId)) {
            return peerUserId.trim();
        }
        if (!TextUtils.isEmpty(peerIp)) {
            return peerIp.trim() + ":" + (peerTcpPort > 0 ? peerTcpPort : TcpConnection.DEFAULT_TCP_PORT);
        }
        return "unknown:" + (peerTcpPort > 0 ? peerTcpPort : TcpConnection.DEFAULT_TCP_PORT);
    }

    public static String buildConversationId(TcpConnection.PeerIdentity peer) {
        if (peer == null) {
            return buildConversationId(null, null, TcpConnection.DEFAULT_TCP_PORT);
        }
        return buildConversationId(peer.userId, peer.ip, peer.tcpPort);
    }

    public static String buildConversationId(PeerDevice peer) {
        if (peer == null) {
            return buildConversationId(null, null, TcpConnection.DEFAULT_TCP_PORT);
        }
        return buildConversationId(peer.userId, peer.ip, peer.tcpPort);
    }

    public static boolean hasStableUserId(String peerUserId) {
        return !TextUtils.isEmpty(peerUserId);
    }
}

