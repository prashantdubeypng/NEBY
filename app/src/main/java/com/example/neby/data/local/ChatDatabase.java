package com.example.neby.data.local;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

@Database(entities = {ChatMessageEntity.class}, version = 2, exportSchema = false)
public abstract class ChatDatabase extends RoomDatabase {

    private static final String DB_NAME = "neby_chat.db";
    private static volatile ChatDatabase instance;

    public abstract ChatMessageDao chatMessageDao();

    public static ChatDatabase getInstance(Context context) {
        ChatDatabase local = instance;
        if (local == null) {
            synchronized (ChatDatabase.class) {
                local = instance;
                if (local == null) {
                    local = Room.databaseBuilder(context.getApplicationContext(), ChatDatabase.class, DB_NAME)
                            .fallbackToDestructiveMigration()
                            .build();
                    instance = local;
                }
            }
        }
        return local;
    }
}

