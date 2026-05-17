package com.example.neby.services;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.neby.R;
import com.example.neby.data.local.ChatDatabase;
import com.example.neby.data.local.ChatMessageEntity;
import com.google.android.material.button.MaterialButton;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows the list of saved conversations so the user can switch between peers.
 */
public class ConversationListActivity extends AppCompatActivity {

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault());
    private final List<ChatMessageEntity> conversations = new ArrayList<>();

    private ChatDatabase chatDatabase;
    private TcpConnection tcpConnection;

    private ListView conversationListView;
    private TextView emptyView;
    private MaterialButton refreshButton;
    private final ConversationAdapter adapter = new ConversationAdapter();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_conversation_list);

        chatDatabase = ChatDatabase.getInstance(this);
        tcpConnection = TcpConnection.getInstance(this);

        conversationListView = findViewById(R.id.conversationListView);
        emptyView = findViewById(R.id.conversationEmptyState);
        refreshButton = findViewById(R.id.buttonRefreshConversations);

        conversationListView.setAdapter(adapter);
        conversationListView.setEmptyView(emptyView);
        conversationListView.setOnItemClickListener((parent, view, position, id) -> openConversation(conversations.get(position)));
        refreshButton.setOnClickListener(v -> loadConversations());

        loadConversations();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadConversations();
    }

    private void loadConversations() {
        if (chatDatabase == null) {
            return;
        }

        databaseExecutor.execute(() -> {
            List<ChatMessageEntity> rows = chatDatabase.chatMessageDao().getLatestMessagesForConversations();
            mainHandler.post(() -> {
                conversations.clear();
                if (rows != null) {
                    conversations.addAll(rows);
                }
                adapter.notifyDataSetChanged();
            });
        });
    }

    private void openConversation(ChatMessageEntity row) {
        if (row == null) {
            return;
        }

        String conversationId = ConversationIdentity.buildConversationId(row.peerUserId, row.peerIp, row.peerTcpPort);

        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra(ChatActivity.EXTRA_PEER_USER_ID, safe(row.peerUserId));
        intent.putExtra(ChatActivity.EXTRA_PEER_USERNAME, displayName(row));
        intent.putExtra(ChatActivity.EXTRA_PEER_DEVICE_NAME, safe(row.peerDeviceName));
        intent.putExtra(ChatActivity.EXTRA_PEER_IP, safe(row.peerIp));
        intent.putExtra(ChatActivity.EXTRA_PEER_TCP_PORT, row.peerTcpPort > 0 ? row.peerTcpPort : TcpConnection.DEFAULT_TCP_PORT);
        intent.putExtra(ChatActivity.EXTRA_CONVERSATION_ID, conversationId);
        startActivity(intent);
    }

    private String displayName(ChatMessageEntity row) {
        if (row == null) {
            return "Unknown";
        }
        if (row.peerUsername != null && !row.peerUsername.trim().isEmpty()) {
            return row.peerUsername.trim();
        }
        if (row.peerDeviceName != null && !row.peerDeviceName.trim().isEmpty()) {
            return row.peerDeviceName.trim();
        }
        if (row.peerUserId != null && !row.peerUserId.trim().isEmpty()) {
            return row.peerUserId.trim();
        }
        return "Unknown";
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "" : value.trim();
    }

    private final class ConversationAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return conversations.size();
        }

        @Override
        public Object getItem(int position) {
            return conversations.get(position);
        }

        @Override
        public long getItemId(int position) {
            return conversations.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(parent.getContext()).inflate(android.R.layout.simple_list_item_2, parent, false);
                holder = new ViewHolder();
                holder.title = convertView.findViewById(android.R.id.text1);
                holder.subtitle = convertView.findViewById(android.R.id.text2);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            ChatMessageEntity row = conversations.get(position);
            String conversationId = ConversationIdentity.buildConversationId(row.peerUserId, row.peerIp, row.peerTcpPort);
            boolean online = tcpConnection != null && tcpConnection.getActiveConnection(conversationId) != null;
            String title = displayName(row) + (online ? " • Online" : " • Offline");
            String preview = (row.outgoing ? "You: " : "") + safe(row.content);
            String time = timeFormat.format(new Date(row.timestamp));
            holder.title.setText(title);
            holder.subtitle.setText(preview + "\n" + time + " • Port " + (row.peerTcpPort > 0 ? row.peerTcpPort : TcpConnection.DEFAULT_TCP_PORT));
            return convertView;
        }
    }

    private static final class ViewHolder {
        TextView title;
        TextView subtitle;
    }

    @Override
    protected void onDestroy() {
        databaseExecutor.shutdownNow();
        super.onDestroy();
    }
}
