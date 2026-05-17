package com.example.neby.services;

import android.content.Context;
import android.util.Log;

import com.example.neby.UserPrefs;
import com.google.gson.Gson;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * File/video transfer channel that uses a separate TCP port from text chat.
 */
public final class FileTransferService {

    private static final String TAG = "FileTransferService";
    public static final int DEFAULT_FILE_PORT = 50002;

    private static final String TYPE_FILE_REQUEST = "file_request";
    private static final String TYPE_FILE_ACCEPT = "file_accept";
    private static final String TYPE_FILE_REJECT = "file_reject";

    private static final long OUTGOING_TIMEOUT_MS = 30_000L;
    private static final long INCOMING_TIMEOUT_MS = 60_000L;

    private static final FileTransferService INSTANCE = new FileTransferService();

    public interface TransferListener {
        void onIncomingRequest(FileRequest request, DecisionHandler decisionHandler);

        void onTransferStarted(FileSession session);

        void onTransferProgress(String requestId, long bytesTransferred, long totalBytes);

        void onTransferCompleted(FileSession session, File file);

        void onTransferRejected(FileRequest request, String reason);

        void onStatusChanged(String message);

        void onError(Exception e);
    }

    public interface DecisionHandler {
        void accept();

        void decline();
    }

    public static final class FileIdentity {
        public String userId;
        public String username;
        public String deviceName;
        public String ip;
        public int filePort;
        public String displayName() {
            if (username != null && !username.trim().isEmpty()) return username.trim();
            if (deviceName != null && !deviceName.trim().isEmpty()) return deviceName.trim();
            if (userId != null && !userId.trim().isEmpty()) return userId.trim();
            return "Unknown";
        }
    }

    public static final class FileRequest {
        public String type;
        public String requestId;
        public FileIdentity sender;
        public String fileName;
        public long fileSize;
        public String mimeType;
        public long createdAt;

        public String displayName() {
            return sender == null ? "Unknown" : sender.displayName();
        }
    }

    public static final class FileResponse {
        public String type;
        public String requestId;
        public boolean accepted;
        public String reason;
        public long createdAt;
    }

    public static final class FileSession implements Closeable {
        private final FileTransferService owner;
        private final String requestId;
        private final FileIdentity peer;
        private final Socket socket;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        FileSession(FileTransferService owner, String requestId, FileIdentity peer, Socket socket) {
            this.owner = owner;
            this.requestId = requestId;
            this.peer = peer;
            this.socket = socket;
        }

        public String getRequestId() { return requestId; }
        public FileIdentity getPeer() { return peer; }
        public boolean isOpen() { return !closed.get() && socket != null && socket.isConnected() && !socket.isClosed(); }

        @Override
        public synchronized void close() throws IOException {
            if (closed.getAndSet(true)) return;
            owner.closeQuietly(socket);
            owner.removeSession(requestId, peer == null ? null : peer.userId);
        }
    }

    private static final class IncomingFileHandshake {
        final FileRequest request;
        final Socket socket;
        final CountDownLatch decisionLatch = new CountDownLatch(1);
        final AtomicBoolean accepted = new AtomicBoolean(false);
        final AtomicBoolean declined = new AtomicBoolean(false);
        final AtomicBoolean proceeding = new AtomicBoolean(false);
        final File tempFile;
        IncomingFileHandshake(FileRequest request, Socket socket, File tempFile) {
            this.request = request;
            this.socket = socket;
            this.tempFile = tempFile;
        }
        void accept() { accepted.compareAndSet(false, true); decisionLatch.countDown(); }
        void decline() { declined.compareAndSet(false, true); decisionLatch.countDown(); }
    }

    private volatile Context appContext;
    private final Gson gson = new Gson();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService ioExecutor = Executors.newCachedThreadPool();
    private final Map<String, FileSession> activeSessions = new ConcurrentHashMap<>();
    private final Map<String, IncomingFileHandshake> pendingIncoming = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    private volatile ServerSocket serverSocket;
    private volatile TransferListener listener;
    private volatile int localFilePort = DEFAULT_FILE_PORT;

    private FileTransferService() {
    }

    public static FileTransferService getInstance(Context context) {
        if (context != null) {
            synchronized (INSTANCE.lock) {
                INSTANCE.appContext = context.getApplicationContext();
            }
        }
        return INSTANCE;
    }

    public void setTransferListener(TransferListener listener) {
        this.listener = listener;
    }

    public int getLocalFilePort() {
        return localFilePort;
    }

    public boolean isRunning() {
        return running.get();
    }

    public synchronized boolean ensureListening() {
        if (running.get()) return true;
        if (appContext == null) return false;
        if (!UserPrefs.hasUsername(appContext) || !UserPrefs.hasUserId(appContext)) {
            notifyStatus("File transfer listener not started: username/userId missing");
            return false;
        }
        try {
            localFilePort = DEFAULT_FILE_PORT;
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new java.net.InetSocketAddress(localFilePort));
            running.set(true);
            ioExecutor.execute(this::acceptLoop);
            notifyStatus("File transfer listener started on port " + localFilePort);
            return true;
        } catch (Exception e) {
            notifyError(e);
            stop();
            return false;
        }
    }

    public synchronized void stop() {
        if (!running.getAndSet(false)) return;
        closeQuietly(serverSocket);
        serverSocket = null;
        for (FileSession session : activeSessions.values()) closeQuietly(session);
        activeSessions.clear();
        for (IncomingFileHandshake handshake : pendingIncoming.values()) closeQuietly(handshake.socket);
        pendingIncoming.clear();
        notifyStatus("File transfer listener stopped");
    }

    public String requestFileTransfer(PeerDevice peer, File file) {
        if (peer == null || file == null || !file.exists() || !file.isFile()) {
            return null;
        }
        if (!ensureListening()) {
            notifyStatus("File transfer not sent: listener is not ready");
            return null;
        }
        String requestId = UUID.randomUUID().toString();
        ioExecutor.execute(() -> doOutgoingTransfer(peer, file, requestId));
        return requestId;
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                ServerSocket localServer = serverSocket;
                if (localServer == null) return;
                Socket socket = localServer.accept();
                ioExecutor.execute(() -> handleAcceptedSocket(socket));
            } catch (IOException e) {
                if (running.get()) notifyError(e);
                return;
            }
        }
    }

    private void handleAcceptedSocket(Socket socket) {
        try {
            socket.setSoTimeout((int) INCOMING_TIMEOUT_MS);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = new BufferedOutputStream(socket.getOutputStream());
            java.io.DataInputStream dataIn = new java.io.DataInputStream(in);
            java.io.DataOutputStream dataOut = new java.io.DataOutputStream(out);

            String type = dataIn.readUTF();
            if (!TYPE_FILE_REQUEST.equals(type)) {
                throw new IOException("Invalid file request");
            }

            FileRequest request = new FileRequest();
            request.type = type;
            request.requestId = dataIn.readUTF();
            String senderJson = dataIn.readUTF();
            request.sender = gson.fromJson(senderJson, FileIdentity.class);
            request.fileName = dataIn.readUTF();
            request.fileSize = dataIn.readLong();
            request.mimeType = dataIn.readUTF();
            request.createdAt = System.currentTimeMillis();

            File tempFile = new File(appContext.getCacheDir(), safeFileName(request.fileName));
            IncomingFileHandshake handshake = new IncomingFileHandshake(request, socket, tempFile);
            pendingIncoming.put(request.requestId, handshake);

            DecisionHandler decisionHandler = new DecisionHandler() {
                @Override public void accept() { handshake.accept(); }
                @Override public void decline() { handshake.decline(); }
            };
            notifyIncomingRequest(request, decisionHandler);

            boolean answered = handshake.decisionLatch.await(INCOMING_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            pendingIncoming.remove(request.requestId);
            if (!answered || handshake.declined.get()) {
                writeResponse(dataOut, TYPE_FILE_REJECT, request.requestId, "Rejected by user");
                notifyRejected(request, "Rejected by user");
                closeQuietly(socket);
                return;
            }

            writeResponse(dataOut, TYPE_FILE_ACCEPT, request.requestId, null);
            notifyStarted(request);

            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                byte[] buffer = new byte[8192];
                long remaining = request.fileSize;
                long transferred = 0L;
                while (remaining > 0) {
                    int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (read == -1) break;
                    fos.write(buffer, 0, read);
                    remaining -= read;
                    transferred += read;
                    notifyProgress(request.requestId, transferred, request.fileSize);
                }
                fos.flush();
            }

            FileSession session = new FileSession(this, request.requestId, request.sender, socket);
            activeSessions.put(request.sender == null || request.sender.userId == null ? request.requestId : request.sender.userId, session);
            notifyCompleted(session, tempFile);
        } catch (SocketTimeoutException e) {
            if (running.get()) notifyError(e);
            closeQuietly(socket);
        } catch (Exception e) {
            notifyError(e);
            closeQuietly(socket);
        }
    }

    private void doOutgoingTransfer(PeerDevice peer, File file, String requestId) {
        Socket socket = null;
        try {
            socket = new Socket(peer.ip, peer.filePort > 0 ? peer.filePort : DEFAULT_FILE_PORT);
            socket.setSoTimeout((int) OUTGOING_TIMEOUT_MS);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = new BufferedOutputStream(socket.getOutputStream());
            java.io.DataInputStream dataIn = new java.io.DataInputStream(in);
            java.io.DataOutputStream dataOut = new java.io.DataOutputStream(out);

            FileTransferService.FileIdentity identity = new FileTransferService.FileIdentity();
            identity.userId = UserPrefs.getUserId(appContext);
            identity.username = UserPrefs.getUsername(appContext);
            identity.deviceName = android.os.Build.MODEL;
            identity.ip = null;
            identity.filePort = localFilePort;

            dataOut.writeUTF(TYPE_FILE_REQUEST);
            dataOut.writeUTF(requestId);
            dataOut.writeUTF(gson.toJson(identity));
            dataOut.writeUTF(file.getName());
            dataOut.writeLong(file.length());
            dataOut.writeUTF("application/octet-stream");
            dataOut.flush();

            String responseType = dataIn.readUTF();
            String responseRequestId = dataIn.readUTF();
            if (!requestId.equals(responseRequestId)) {
                throw new IOException("File transfer response mismatch");
            }
            if (!TYPE_FILE_ACCEPT.equals(responseType)) {
                String reason = dataIn.readUTF();
                notifyStatus("File transfer rejected: " + reason);
                closeQuietly(socket);
                return;
            }

            notifyStarted(null);
            try (FileInputStream fis = new FileInputStream(file)) {
                byte[] buffer = new byte[8192];
                long transferred = 0L;
                int read;
                while ((read = fis.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    transferred += read;
                    notifyProgress(requestId, transferred, file.length());
                }
                out.flush();
            }

            FileSession session = new FileSession(this, requestId, toFileIdentity(peer), socket);
            activeSessions.put(peer.userId, session);
            notifyCompleted(session, file);
        } catch (Exception e) {
            notifyError(e);
            closeQuietly(socket);
        }
    }

    private void writeResponse(java.io.DataOutputStream out, String type, String requestId, String reason) throws IOException {
        out.writeUTF(type);
        out.writeUTF(requestId == null ? "" : requestId);
        out.writeUTF(reason == null ? "" : reason);
        out.flush();
    }

    private void notifyIncomingRequest(FileRequest request, DecisionHandler decisionHandler) {
        TransferListener current = listener;
        if (current != null) current.onIncomingRequest(request, decisionHandler);
    }

    private void notifyStarted(FileRequest request) {
        TransferListener current = listener;
        if (current != null && request != null) current.onTransferStarted(new FileSession(this, request.requestId, request.sender, null));
    }

    private void notifyProgress(String requestId, long transferred, long total) {
        TransferListener current = listener;
        if (current != null) current.onTransferProgress(requestId, transferred, total);
    }

    private void notifyCompleted(FileSession session, File file) {
        TransferListener current = listener;
        if (current != null) current.onTransferCompleted(session, file);
    }

    private void notifyRejected(FileRequest request, String reason) {
        TransferListener current = listener;
        if (current != null) current.onTransferRejected(request, reason);
    }

    private void notifyStatus(String message) {
        Log.d(TAG, message);
        TransferListener current = listener;
        if (current != null) current.onStatusChanged(message);
    }

    private void notifyError(Exception e) {
        Log.e(TAG, "File transfer error", e);
        TransferListener current = listener;
        if (current != null) current.onError(e);
    }

    private void removeSession(String requestId, String peerUserId) {
        if (peerUserId != null) activeSessions.remove(peerUserId);
    }

    private FileIdentity toFileIdentity(PeerDevice peer) {
        if (peer == null) {
            return null;
        }
        FileIdentity identity = new FileIdentity();
        identity.userId = peer.userId;
        identity.username = peer.username;
        identity.deviceName = peer.deviceName;
        identity.ip = peer.ip;
        identity.filePort = peer.filePort;
        return identity;
    }

    private String safeFileName(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) return "incoming_" + System.currentTimeMillis();
        return fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try { closeable.close(); } catch (IOException ignored) {}
    }

    private void closeQuietly(Socket socket) {
        if (socket == null) return;
        try { socket.close(); } catch (IOException ignored) {}
    }

    private void closeQuietly(ServerSocket socket) {
        if (socket == null) return;
        try { socket.close(); } catch (IOException ignored) {}
    }

    private void closeQuietly(FileSession session) {
        if (session == null) return;
        try { session.close(); } catch (IOException ignored) {}
    }
}


