package com.example.neby.services;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.neby.UserPrefs;
import com.example.neby.R;
import com.example.neby.data.local.ChatDatabase;
import com.example.neby.data.local.ChatMessageEntity;
import com.google.android.material.button.MaterialButton;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Basic chat screen for encrypted peer-to-peer conversations.
 */
public class ChatActivity extends AppCompatActivity {

    private static final String TAG = "ChatActivity";

    public static final String EXTRA_PEER_USER_ID = "extra_peer_user_id";
    public static final String EXTRA_PEER_USERNAME = "extra_peer_username";
    public static final String EXTRA_PEER_DEVICE_NAME = "extra_peer_device_name";
    public static final String EXTRA_PEER_IP = "extra_peer_ip";
    public static final String EXTRA_PEER_TCP_PORT = "extra_peer_tcp_port";
    public static final String EXTRA_CONVERSATION_ID = "extra_conversation_id";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService receiverExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService sendExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean receiverRunning = new AtomicBoolean(false);
    private final List<ChatLine> lines = new ArrayList<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private ChatDatabase chatDatabase;
    private TcpConnection tcpConnection;
    private TcpConnection.ActiveConnection activeConnection;

    private String peerUserId;
    private String peerUsername;
    private String peerDeviceName;
    private String peerIp;
    private int peerTcpPort;
    private String conversationId;

    private TextView textChatTitle;
    private TextView textChatSubtitle;
    private LinearLayout messagesContainer;
    private ScrollView messagesScroll;
    private EditText editMessage;
    private MaterialButton buttonSend;
    private TextView textEmptyState;

    private static final class ChatLine {
        final String text;
        final boolean outgoing;
        final long timestamp;

        ChatLine(String text, boolean outgoing, long timestamp) {
            this.text = text;
            this.outgoing = outgoing;
            this.timestamp = timestamp;
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        tcpConnection = TcpConnection.getInstance(this);
        chatDatabase = ChatDatabase.getInstance(this);
        peerUserId = getIntent().getStringExtra(EXTRA_PEER_USER_ID);
        peerUsername = safe(getIntent().getStringExtra(EXTRA_PEER_USERNAME));
        peerDeviceName = safe(getIntent().getStringExtra(EXTRA_PEER_DEVICE_NAME));
        peerIp = safe(getIntent().getStringExtra(EXTRA_PEER_IP));
        peerTcpPort = getIntent().getIntExtra(EXTRA_PEER_TCP_PORT, TcpConnection.DEFAULT_TCP_PORT);
        conversationId = safe(getIntent().getStringExtra(EXTRA_CONVERSATION_ID));
        if (TextUtils.isEmpty(conversationId)) {
            conversationId = ConversationIdentity.buildConversationId(peerUserId, peerIp, peerTcpPort);
        }

        textChatTitle = findViewById(R.id.textChatTitle);
        textChatSubtitle = findViewById(R.id.textChatSubtitle);
        messagesScroll = findViewById(R.id.messagesScroll);
        messagesContainer = findViewById(R.id.messagesContainer);
        editMessage = findViewById(R.id.editMessage);
        buttonSend = findViewById(R.id.buttonSend);
        textEmptyState = findViewById(R.id.textEmptyState);

        textChatTitle.setText(peerUsername);
        textChatSubtitle.setText(getString(R.string.chat_subtitle_format, peerDeviceName, peerIp, peerTcpPort));

        refreshActiveConnection();
        loadHistory();

        buttonSend.setOnClickListener(v -> sendMessage());
        editMessage.setOnEditorActionListener((v, actionId, event) -> {
            boolean send = actionId == EditorInfo.IME_ACTION_SEND
                    || (event != null && event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_ENTER);
            if (send) {
                sendMessage();
                return true;
            }
            return false;
        });

        if (activeConnection != null) {
            addSystemMessage(getString(R.string.chat_connected_message, peerUsername));
            startReceiverLoop();
        } else {
            buttonSend.setEnabled(false);
            editMessage.setEnabled(false);
            addSystemMessage(getString(R.string.chat_read_only_history));
        }
    }

    private void loadHistory() {
        if (chatDatabase == null || TextUtils.isEmpty(conversationId)) {
            return;
        }

        databaseExecutor.execute(() -> {
            List<ChatMessageEntity> history = chatDatabase.chatMessageDao().getConversation(conversationId.trim());
            mainHandler.post(() -> renderHistory(history));
        });
    }

    private void renderHistory(List<ChatMessageEntity> history) {
        messagesContainer.removeAllViews();
        lines.clear();

        if (history == null || history.isEmpty()) {
            if (textEmptyState != null) {
                textEmptyState.setVisibility(View.VISIBLE);
            }
            return;
        }

        if (textEmptyState != null) {
            textEmptyState.setVisibility(View.GONE);
        }

        for (ChatMessageEntity message : history) {
            if (message == null) continue;
            boolean outgoing = message.outgoing;
            String content = message.content == null ? "" : message.content;
            long timestamp = message.timestamp;
            lines.add(new ChatLine(content, outgoing, timestamp));
            messagesContainer.addView(buildBubble(content, outgoing, false, timestamp));
        }

        scrollToBottom();
    }

    private void startReceiverLoop() {
        receiverRunning.set(true);
        receiverExecutor.execute(() -> {
            while (receiverRunning.get()) {
                try {
                    TcpConnection.ActiveConnection connection = refreshActiveConnection();
                    if (connection == null || !connection.isOpen()) {
                        break;
                    }
                    String message = connection.readAndDecryptMessage();
                    if (message == null) {
                        break;
                    }
                    final String finalMessage = message;
                    long timestamp = System.currentTimeMillis();
                    persistMessage(finalMessage, false, timestamp);
                    mainHandler.post(() -> addMessage(finalMessage, false, timestamp));
                } catch (java.net.SocketTimeoutException timeout) {
                    // Poll again so the UI can stop the loop quickly.
                } catch (Exception e) {
                    Log.e(TAG, "Receive loop failed", e);
                    mainHandler.post(() -> {
                        Toast.makeText(this, R.string.chat_connection_lost, Toast.LENGTH_SHORT).show();
                        finish();
                    });
                    break;
                }
            }
        });
    }

    private void sendMessage() {
        String text = editMessage.getText() == null ? "" : editMessage.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            return;
        }

        final TcpConnection.ActiveConnection connection = refreshActiveConnection();
        if (connection == null || !connection.isOpen()) {
            Toast.makeText(this, R.string.chat_connection_not_ready, Toast.LENGTH_SHORT).show();
            return;
        }

        final String finalText = text;
        final long timestamp = System.currentTimeMillis();
        editMessage.setText("");
        sendExecutor.execute(() -> {
            try {
                TcpConnection.ActiveConnection latestConnection = refreshActiveConnection();
                if (latestConnection == null || !latestConnection.isOpen()) {
                    throw new IOException("Connection is not ready yet");
                }
                latestConnection.sendEncryptedMessage(finalText);
                saveOutgoingMessage(finalText, timestamp);
                mainHandler.post(() -> addMessage(finalText, true, timestamp));
            } catch (Exception e) {
                Log.e(TAG, "sendMessage failed", e);
                mainHandler.post(() -> Toast.makeText(this, formatChatError(e), Toast.LENGTH_LONG).show());
            }
        });
    }

    private TcpConnection.ActiveConnection refreshActiveConnection() {
        if (tcpConnection == null || TextUtils.isEmpty(conversationId)) {
            activeConnection = null;
            return null;
        }

        TcpConnection.ActiveConnection connection = tcpConnection.getActiveConnection(conversationId.trim());
        activeConnection = connection;
        return connection;
    }

    private void saveOutgoingMessage(String text, long timestamp) {
        persistMessage(text, true, timestamp);
    }

    private void addSystemMessage(String text) {
        if (textEmptyState != null) {
            textEmptyState.setVisibility(View.GONE);
        }
        TextView view = buildBubble(text, false, true, System.currentTimeMillis());
        messagesContainer.addView(view);
        scrollToBottom();
    }

    private void addMessage(String text, boolean outgoing, long timestamp) {
        lines.add(new ChatLine(text, outgoing, timestamp));
        if (textEmptyState != null) {
            textEmptyState.setVisibility(lines.isEmpty() ? View.VISIBLE : View.GONE);
        }
        TextView view = buildBubble(text, outgoing, false, timestamp);
        messagesContainer.addView(view);
        scrollToBottom();
    }

    private TextView buildBubble(String text, boolean outgoing, boolean system, long timestamp) {
        TextView bubble = new TextView(this);
        String displayText = system ? text : text + "\n" + timeFormat.format(new Date(timestamp));
        bubble.setText(displayText);
        bubble.setTextSize(15f);
        bubble.setTextColor(getResources().getColor(android.R.color.black, getTheme()));
        bubble.setPadding(24, 18, 24, 18);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = 10;
        params.bottomMargin = 10;
        params.leftMargin = outgoing ? 80 : 12;
        params.rightMargin = outgoing ? 12 : 80;
        params.gravity = outgoing ? android.view.Gravity.END : android.view.Gravity.START;
        bubble.setLayoutParams(params);
        if (system) {
            bubble.setBackgroundResource(R.drawable.bg_chat_bubble_system);
            bubble.setTextColor(getResources().getColor(R.color.chat_text_primary, getTheme()));
        } else if (outgoing) {
            bubble.setBackgroundResource(R.drawable.bg_chat_bubble_sent);
            bubble.setTextColor(getResources().getColor(R.color.chat_text_on_sent, getTheme()));
        } else {
            bubble.setBackgroundResource(R.drawable.bg_chat_bubble_received);
            bubble.setTextColor(getResources().getColor(R.color.chat_text_primary, getTheme()));
        }
        return bubble;
    }

    private void scrollToBottom() {
        messagesScroll.post(() -> messagesScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void persistMessage(String content, boolean outgoing, long timestamp) {
        if (chatDatabase == null || TextUtils.isEmpty(conversationId)) {
            return;
        }

        final ChatMessageEntity entity = new ChatMessageEntity();
        entity.conversationId = conversationId.trim();
        entity.peerUserId = TextUtils.isEmpty(peerUserId) ? conversationId.trim() : peerUserId.trim();
        entity.peerUsername = peerUsername;
        entity.peerDeviceName = peerDeviceName;
        entity.peerIp = peerIp;
        entity.peerTcpPort = peerTcpPort;
        entity.senderUserId = outgoing ? UserPrefs.getUserId(this) : entity.peerUserId;
        entity.senderName = outgoing ? UserPrefs.getUsername(this) : peerUsername;
        entity.content = content;
        entity.outgoing = outgoing;
        entity.messageType = "text";
        entity.timestamp = timestamp;

        databaseExecutor.execute(() -> chatDatabase.chatMessageDao().insert(entity));
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "Unknown" : value.trim();
    }

    private String formatChatError(Exception e) {
        String message = e == null ? null : e.getMessage();
        if (TextUtils.isEmpty(message)) {
            message = e == null ? "Unknown error" : e.getClass().getSimpleName();
        }
        return getString(R.string.chat_send_failed_detail, message);
    }

    @Override
    protected void onDestroy() {
        receiverRunning.set(false);
        receiverExecutor.shutdownNow();
        sendExecutor.shutdownNow();
        databaseExecutor.shutdownNow();
        super.onDestroy();
    }
}




