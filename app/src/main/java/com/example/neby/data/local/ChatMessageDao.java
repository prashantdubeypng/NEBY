package com.example.neby.data.local;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ChatMessageDao {

    @Insert
    long insert(ChatMessageEntity message);

    @Insert
    List<Long> insertAll(List<ChatMessageEntity> messages);

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY timestamp ASC, id ASC")
    List<ChatMessageEntity> getConversation(String conversationId);

    @Query("SELECT * FROM chat_messages WHERE id IN (SELECT MAX(id) FROM chat_messages GROUP BY conversationId) ORDER BY timestamp DESC, id DESC")
    List<ChatMessageEntity> getLatestMessagesForConversations();

    @Query("DELETE FROM chat_messages WHERE timestamp < :cutoffMillis")
    int deleteOlderThan(long cutoffMillis);

    @Delete
    int delete(ChatMessageEntity message);
}

