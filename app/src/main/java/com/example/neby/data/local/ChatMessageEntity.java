package com.example.neby.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "chat_messages",
        indices = {
                @Index("conversationId"),
                @Index("peerUserId"),
                @Index("timestamp")
        }
)
public class ChatMessageEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String conversationId;

    public String peerUserId;
    public String peerUsername;
    public String peerDeviceName;
    public String peerIp;
    public int peerTcpPort;
    public String senderUserId;
    public String senderName;
    public String content;
    public boolean outgoing;
    public String messageType;
    public long timestamp;
}

