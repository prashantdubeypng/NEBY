package com.example.neby.services;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import com.example.neby.UserPrefs;
import com.google.gson.Gson;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * TCP layer for peer-to-peer connection requests, popup approval, handshake, and session setup.
 * UDP discovery finds the peer; this class opens the TCP socket and performs the secure setup.
 */
public final class TcpConnection {

	private static final String TAG = "TcpConnection";
//	TCP port through which the devices share the message to each other
	public static final int DEFAULT_TCP_PORT = 50001;
// it is the message that we share , in the TCP packet
	private static final String TYPE_CONNECT_REQUEST = "connect_request";
	private static final String TYPE_CONNECT_ACCEPT = "connect_accept";
	private static final String TYPE_CONNECT_REJECT = "connect_reject";
	// when the connection established then under that hood we can get the messages
	private static final String TYPE_CHAT = "chat_message";
// it is the time for which we will listen and wait for the messages
	private static final long OUTGOING_TIMEOUT_MS = 30_000L;
	private static final long INCOMING_TIMEOUT_MS = 45_000L;
// instance for using the variables in the class by making the composite relation -> has a
	private static final TcpConnection INSTANCE = new TcpConnection();

	/**
	 * It is the interface that we have to implement
	 */
	public interface ConnectionListener {
		void onIncomingRequest(ConnectionRequest request, DecisionHandler decisionHandler);

		void onConnectionEstablished(ActiveConnection connection);

		void onConnectionRejected(ConnectionRequest request, String reason);

		void onConnectionClosed(String requestId, String peerUserId);

		void onStatusChanged(String message);

		void onError(Exception e);
	}
// it is used when we get the connection request that , it's our decision that we want to make the connection or not
	public interface DecisionHandler {
		void accept();

		void decline();
	}
// it is for saving and showing the peer identity in the popup connection message
	public static final class PeerIdentity {
		public String userId;
		public String username;
		public String deviceName;
		public String ip;
		public int tcpPort;
		public String ssid;

	/**
	 * we have to display the username in the popup message so we used that
	 * @return
	 */
		public String displayName() {
			if (username != null && !username.trim().isEmpty()) {
				return username.trim();
			}
			if (deviceName != null && !deviceName.trim().isEmpty()) {
				return deviceName.trim();
			}
			if (userId != null && !userId.trim().isEmpty()) {
				return userId.trim();
			}
			return "Unknown";
		}
	}

	/**
	 * it is for making the record of the user sending the request to the other peer
	 */
	public static final class ConnectionRequest {
		public String type;
		public String requestId;
		public PeerIdentity requester;
		public String requesterRsaPublicKey;
		public String requesterDhPublicKey;
		public String signature;
		public long createdAt;
// using the requester.displayname form the previous class
		public String displayName() {
			return requester == null ? "Unknown" : requester.displayName();
		}
	}

	/**
	 * it is the response that we send by either accepting or rejecting the connection request
	 */
	public static final class ConnectionResponse {
		public String type;
		public String requestId;
		public boolean accepted;
		public String reason;
		public PeerIdentity responder;
		public String responderRsaPublicKey;
		public String responderDhPublicKey;
		public String signature;
		public long createdAt;
	}

	/**
	 * @Closeable it is the library that I used to properly closed the active resources so there no resources leakage
	 * it is coming in the Google guava package
	 * This class going t manage all the active chat sessions, and if connection gets disconnected prevent the memory
	 * leakages
	 * @Atomicbolean closed it is the flag that tell is that connection is closed or not, we used that because it is the
	 * thread safe
	 * Internally we are saving the active connections secret, so we can encrypt the message and decrypt the message as it needed
	 * each connection have its own separate socket, (socket is the endpoint through which the two machines can communicate)
	 */
	public static final class ActiveConnection implements Closeable {
		private final TcpConnection owner;
		private final String requestId;
		private final String conversationId;
		private final PeerIdentity peer;
		private final Socket socket;
		// it is used to read the incoming message from the device
		private final BufferedReader reader;
//		it is used to write the message in the packets
		private final BufferedWriter writer;

		private final SecretKey sessionKey;
		private final AtomicBoolean closed = new AtomicBoolean(false);
//Constructor
		ActiveConnection(TcpConnection owner, String requestId, String conversationId, PeerIdentity peer, Socket socket,
						 BufferedReader reader, BufferedWriter writer, SecretKey sessionKey) {
			this.owner = owner;
			this.requestId = requestId;
			this.conversationId = conversationId;
			this.peer = peer;
			this.socket = socket;
			this.reader = reader;
			this.writer = writer;
			this.sessionKey = sessionKey;
		}
// request id
		public String getRequestId() {
			return requestId;
		}

		public String getConversationId() {
			return conversationId;
		}
// users details that were saved about the peer devices that are sending the request
		public PeerIdentity getPeer() {
			return peer;
		}
// the connection secret key
		public SecretKey getSessionKey() {
			return sessionKey;
		}
// checking if the connection is open or closed
		public boolean isOpen() {
			return !closed.get() && socket != null && socket.isConnected() && !socket.isClosed();
		}

		public synchronized void sendPlainMessage(String payload) throws IOException {
			ensureOpen();
			owner.sendWireMessage(writer, buildChatMessage(payload));
		}

		public synchronized void sendEncryptedMessage(String payload) throws Exception {
			ensureOpen();
			String encrypted = owner.encryptPayload(sessionKey, payload);
			owner.sendWireMessage(writer, buildChatMessage(encrypted));
		}

		public synchronized String readPlainMessage() throws IOException {
			ensureOpen();
			return reader.readLine();
		}

		public synchronized String readAndDecryptMessage() throws Exception {
			ensureOpen();
			String line = reader.readLine();
			if (line == null) {
				return null;
			}
			ConnectionResponse chat = owner.gson.fromJson(line, ConnectionResponse.class);
			if (chat == null || !TYPE_CHAT.equals(chat.type) || chat.reason == null) {
				return line;
			}
			return owner.decryptPayload(sessionKey, chat.reason);
		}

		@Override
		public synchronized void close() throws IOException {
			if (closed.getAndSet(true)) {
				return;
			}
			owner.closeQuietly(reader);
			owner.closeQuietly(writer);
			owner.closeQuietly(socket);
			owner.removeSession(requestId, conversationId);
		}

		private void ensureOpen() throws IOException {
			if (!isOpen()) {
				throw new IOException("Connection is closed");
			}
		}

		private ConnectionResponse buildChatMessage(String payload) {
			ConnectionResponse message = new ConnectionResponse();
			message.type = TYPE_CHAT;
			message.requestId = requestId;
			message.accepted = true;
			message.reason = payload;
			message.createdAt = System.currentTimeMillis();
			return message;
		}
	}

	private static final class IncomingHandshake {
		final ConnectionRequest request;
		final Socket socket;
		final BufferedReader reader;
		final BufferedWriter writer;
		final KeyPair dhKeyPair;
		final CountDownLatch decisionLatch = new CountDownLatch(1);
		final AtomicBoolean accepted = new AtomicBoolean(false);
		final AtomicBoolean declined = new AtomicBoolean(false);
		final AtomicReference<String> declineReason = new AtomicReference<>("Rejected by user");

		IncomingHandshake(ConnectionRequest request, Socket socket, BufferedReader reader,
						  BufferedWriter writer, KeyPair dhKeyPair) {
			this.request = request;
			this.socket = socket;
			this.reader = reader;
			this.writer = writer;
			this.dhKeyPair = dhKeyPair;
		}

		void accept() {
			accepted.compareAndSet(false, true);
			decisionLatch.countDown();
		}

		void decline() {
			declineReason.set("Rejected by user");
			declined.compareAndSet(false, true);
			decisionLatch.countDown();
		}
	}

	private volatile Context appContext;
	private final Gson gson = new Gson();
	private final SecureRandom secureRandom = new SecureRandom();
	private final AtomicBoolean running = new AtomicBoolean(false);
	private final ExecutorService ioExecutor = Executors.newCachedThreadPool();
	private final Map<String, ActiveConnection> activeConnections = new ConcurrentHashMap<>();
	private final Map<String, IncomingHandshake> pendingIncoming = new ConcurrentHashMap<>();

	private final Object keyLock = new Object();
	private volatile KeyPair rsaKeyPair;
	private volatile ServerSocket serverSocket;
	private volatile ConnectionListener listener;
	private volatile int localTcpPort = DEFAULT_TCP_PORT;

	private TcpConnection() {
	}

	public static TcpConnection getInstance(Context context) {
		if (context != null) {
			synchronized (INSTANCE.keyLock) {
				INSTANCE.appContext = context.getApplicationContext();
			}
		}
		return INSTANCE;
	}

	public void setConnectionListener(ConnectionListener listener) {
		this.listener = listener;
	}

	public int getLocalTcpPort() {
		return localTcpPort;
	}

	public boolean isRunning() {
		return running.get();
	}

	public synchronized boolean ensureListening() {
		if (running.get()) {
			return true;
		}
		if (appContext == null) {
			return false;
		}
		if (!UserPrefs.hasUsername(appContext) || !UserPrefs.hasUserId(appContext)) {
			notifyStatus("TCP listener not started: username/userId missing");
			return false;
		}
		try {
			if (appContext == null) {
				return false;
			}
			ensureIdentityKeys();
			localTcpPort = DEFAULT_TCP_PORT;
			serverSocket = new ServerSocket();
			serverSocket.setReuseAddress(true);
			serverSocket.bind(new java.net.InetSocketAddress(localTcpPort));
			running.set(true);
			ioExecutor.execute(this::acceptLoop);
			notifyStatus("TCP listener started on port " + localTcpPort);
			return true;
		} catch (Exception e) {
			notifyError(e);
			stop();
			return false;
		}
	}

	public synchronized void stop() {
		if (!running.getAndSet(false)) {
			return;
		}
		closeQuietly(serverSocket);
		serverSocket = null;
		for (ActiveConnection connection : activeConnections.values()) {
			closeQuietly(connection);
		}
		activeConnections.clear();
		for (IncomingHandshake handshake : pendingIncoming.values()) {
			closeQuietly(handshake.socket);
		}
		pendingIncoming.clear();
		notifyStatus("TCP listener stopped");
	}

	public String requestConnection(PeerDevice peer) {
		if (peer == null) {
			return null;
		}
		String requestId = UUID.randomUUID().toString();
		ioExecutor.execute(() -> {
			if (!ensureListening()) {
				notifyStatus("TCP request not sent: listener is not ready");
				return;
			}
			doOutgoingConnect(peer, requestId);
		});
		return requestId;
	}

	public ActiveConnection getActiveConnection(String peerUserId) {
		if (peerUserId == null || peerUserId.trim().isEmpty()) {
			return null;
		}
		return activeConnections.get(peerUserId.trim());
	}

	public void disconnect(String peerUserId) {
		ActiveConnection connection = peerUserId == null ? null : activeConnections.get(peerUserId.trim());
		closeQuietly(connection);
	}

	private void acceptLoop() {
		while (running.get()) {
			try {
				ServerSocket localServer = serverSocket;
				if (localServer == null) {
					return;
				}
				Socket socket = localServer.accept();
				ioExecutor.execute(() -> handleAcceptedSocket(socket));
			} catch (IOException e) {
				if (running.get()) {
					notifyError(e);
				}
				return;
			}
		}
	}

	private void handleAcceptedSocket(Socket socket) {
		BufferedReader reader = null;
		BufferedWriter writer = null;
		boolean sessionEstablished = false;
		try {
			socket.setSoTimeout((int) INCOMING_TIMEOUT_MS);
			reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

			String firstLine = reader.readLine();
			if (firstLine == null || firstLine.trim().isEmpty()) {
				throw new IOException("Empty connection request");
			}

			ConnectionRequest request = gson.fromJson(firstLine, ConnectionRequest.class);
			if (request == null || !TYPE_CONNECT_REQUEST.equals(request.type) || request.requester == null) {
				throw new IOException("Invalid connection request");
			}

			if (isSelfRequest(request.requester)) {
				sendReject(writer, request.requestId, "Self connection ignored");
				return;
			}

			if (request.requester.userId == null || request.requester.userId.trim().isEmpty()) {
				sendReject(writer, request.requestId, "Missing peer user id");
				return;
			}

			String conversationId = ConversationIdentity.buildConversationId(request.requester);

			verifyIncomingRequestSignature(request);

			KeyPair dhKeyPair = createDhKeyPair();
			IncomingHandshake handshake = new IncomingHandshake(request, socket, reader, writer, dhKeyPair);
			pendingIncoming.put(request.requestId, handshake);

			DecisionHandler decisionHandler = new DecisionHandler() {
				@Override
				public void accept() {
					handshake.accept();
				}

				@Override
				public void decline() {
					handshake.decline();
				}
			};

			notifyIncomingRequest(request, decisionHandler);

			boolean answered = handshake.decisionLatch.await(INCOMING_TIMEOUT_MS, TimeUnit.MILLISECONDS);
			pendingIncoming.remove(request.requestId);
			if (!answered) {
				sendReject(writer, request.requestId, "No response from user");
				notifyRejected(request, "No response from user");
				return;
			}

			if (handshake.declined.get()) {
				sendReject(writer, request.requestId, handshake.declineReason.get());
				notifyRejected(request, handshake.declineReason.get());
				return;
			}

			ConnectionResponse response = buildAcceptResponse(request, dhKeyPair);
			sendWireMessage(writer, response);

			SecretKey sessionKey = deriveSessionKey(handshake.dhKeyPair.getPrivate(), request.requesterDhPublicKey, request.requestId);
			socket.setSoTimeout(1000);
			ActiveConnection connection = new ActiveConnection(this, request.requestId, conversationId, request.requester,
					socket, reader, writer, sessionKey);
			activeConnections.put(conversationId, connection);
			notifyEstablished(connection);
			sessionEstablished = true;
		} catch (SocketTimeoutException e) {
			if (running.get()) {
				notifyError(e);
			}
			closeQuietly(socket);
		} catch (Exception e) {
			notifyError(e);
			closeQuietly(socket);
		} finally {
			if (!sessionEstablished) {
				closeQuietly(reader);
				closeQuietly(writer);
				closeQuietly(socket);
			}
		}
	}

	private void doOutgoingConnect(PeerDevice peer, String requestId) {
		Socket socket = null;
		BufferedReader reader = null;
		BufferedWriter writer = null;
		try {
			PeerIdentity identity = localIdentity();
			if (identity == null) {
				notifyStatus("TCP request aborted: local identity missing");
				return;
			}

			ensureIdentityKeys();
			KeyPair dhKeyPair = createDhKeyPair();
			String conversationId = ConversationIdentity.buildConversationId(peer);
			socket = new Socket(peer.ip, peer.tcpPort > 0 ? peer.tcpPort : DEFAULT_TCP_PORT);
			socket.setSoTimeout((int) OUTGOING_TIMEOUT_MS);
			reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

			ConnectionRequest request = new ConnectionRequest();
			request.type = TYPE_CONNECT_REQUEST;
			request.requestId = requestId;
			request.requester = identity;
			request.requesterRsaPublicKey = encodeKey(getRsaKeyPair().getPublic());
			request.requesterDhPublicKey = encodeKey(dhKeyPair.getPublic());
			request.createdAt = System.currentTimeMillis();
			request.signature = signRequest(request, getRsaKeyPair().getPrivate());

			sendWireMessage(writer, request);

			String responseLine = reader.readLine();
			if (responseLine == null || responseLine.trim().isEmpty()) {
				throw new IOException("No response from peer");
			}

			ConnectionResponse response = gson.fromJson(responseLine, ConnectionResponse.class);
			if (response == null || !requestId.equals(response.requestId)) {
				throw new IOException("Invalid response from peer");
			}

			if (!response.accepted || !TYPE_CONNECT_ACCEPT.equals(response.type)) {
				String reason = response.reason == null ? "Rejected by peer" : response.reason;
				notifyRejected(request, reason);
				closeQuietly(socket);
				return;
			}

			if (response.responder == null || response.responder.userId == null || response.responder.userId.trim().isEmpty()) {
				throw new IOException("Missing responder user id");
			}

			conversationId = ConversationIdentity.buildConversationId(response.responder);

			verifyAcceptSignature(response);

			SecretKey sessionKey = deriveSessionKey(dhKeyPair.getPrivate(), response.responderDhPublicKey, requestId);
			socket.setSoTimeout(1000);
			ActiveConnection connection = new ActiveConnection(this, requestId, conversationId, response.responder,
					socket, reader, writer, sessionKey);
			activeConnections.put(conversationId, connection);
			notifyEstablished(connection);
		} catch (Exception e) {
			notifyError(e);
			closeQuietly(reader);
			closeQuietly(writer);
			closeQuietly(socket);
		}
	}

	private ConnectionResponse buildAcceptResponse(ConnectionRequest request, KeyPair responderDhKeyPair) throws Exception {
		PeerIdentity identity = localIdentity();
		ConnectionResponse response = new ConnectionResponse();
		response.type = TYPE_CONNECT_ACCEPT;
		response.requestId = request.requestId;
		response.accepted = true;
		response.responder = identity;
		response.responderRsaPublicKey = encodeKey(getRsaKeyPair().getPublic());
		response.responderDhPublicKey = encodeKey(responderDhKeyPair.getPublic());
		response.createdAt = System.currentTimeMillis();
		response.signature = signResponse(response, getRsaKeyPair().getPrivate());
		return response;
	}

	private void sendReject(BufferedWriter writer, String requestId, String reason) throws IOException {
		ConnectionResponse response = new ConnectionResponse();
		response.type = TYPE_CONNECT_REJECT;
		response.requestId = requestId;
		response.accepted = false;
		response.reason = reason == null ? "Rejected by user" : reason;
		response.createdAt = System.currentTimeMillis();
		sendWireMessage(writer, response);
	}

	private void sendWireMessage(BufferedWriter writer, Object message) throws IOException {
		if (writer == null) {
			throw new IOException("Socket writer is null");
		}
		writer.write(gson.toJson(message));
		writer.write('\n');
		writer.flush();
	}

	private PeerIdentity localIdentity() {
		if (appContext == null) {
			return null;
		}
		if (!UserPrefs.hasUsername(appContext) || !UserPrefs.hasUserId(appContext)) {
			return null;
		}
		PeerIdentity identity = new PeerIdentity();
		identity.userId = UserPrefs.getUserId(appContext);
		identity.username = UserPrefs.getUsername(appContext);
		identity.deviceName = android.os.Build.MODEL;
		identity.ip = null;
		identity.tcpPort = localTcpPort;
		identity.ssid = null;
		return identity;
	}

	private boolean isSelfRequest(PeerIdentity requester) {
		PeerIdentity local = localIdentity();
		if (local == null || requester == null) {
			return false;
		}
		if (local.userId != null && local.userId.equals(requester.userId)) {
			return true;
		}
		return local.username != null && local.username.equals(requester.username);
	}

	private void notifyIncomingRequest(ConnectionRequest request, DecisionHandler decisionHandler) {
		ConnectionListener current = listener;
		if (current != null) {
			current.onIncomingRequest(request, decisionHandler);
		}
	}

	private void notifyEstablished(ActiveConnection connection) {
		ConnectionListener current = listener;
		if (current != null) {
			current.onConnectionEstablished(connection);
		}
	}

	private void notifyRejected(ConnectionRequest request, String reason) {
		ConnectionListener current = listener;
		if (current != null) {
			current.onConnectionRejected(request, reason);
		}
	}

	private void notifyStatus(String message) {
		Log.d(TAG, message);
		ConnectionListener current = listener;
		if (current != null) {
			current.onStatusChanged(message);
		}
	}

	private void notifyError(Exception e) {
		Log.e(TAG, "TCP error", e);
		ConnectionListener current = listener;
		if (current != null) {
			current.onError(e);
		}
	}

	private void removeSession(String requestId, String conversationId) {
		if (conversationId != null && !conversationId.trim().isEmpty()) {
			activeConnections.remove(conversationId.trim());
		}
		ConnectionListener current = listener;
		if (current != null) {
			current.onConnectionClosed(requestId, conversationId);
		}
	}

	private KeyPair getRsaKeyPair() throws Exception {
		KeyPair current = rsaKeyPair;
		if (current != null) {
			return current;
		}
		synchronized (keyLock) {
			if (rsaKeyPair == null) {
				KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
				generator.initialize(2048, secureRandom);
				rsaKeyPair = generator.generateKeyPair();
			}
			return rsaKeyPair;
		}
	}

	private void ensureIdentityKeys() throws Exception {
		getRsaKeyPair();
	}

	private KeyPair createDhKeyPair() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("DH");
		generator.initialize(2048, secureRandom);
		return generator.generateKeyPair();
	}

	private SecretKey deriveSessionKey(PrivateKey localDhPrivate, String peerDhPublicBase64, String requestId) throws Exception {
		PublicKey peerDhPublic = decodeDhPublicKey(peerDhPublicBase64);
		KeyAgreement agreement = KeyAgreement.getInstance("DH");
		agreement.init(localDhPrivate);
		agreement.doPhase(peerDhPublic, true);
		byte[] sharedSecret = agreement.generateSecret();
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		digest.update(sharedSecret);
		digest.update(requestId.getBytes(StandardCharsets.UTF_8));
		byte[] keyBytes = digest.digest();
		return new SecretKeySpec(Arrays.copyOf(keyBytes, 32), "AES");
	}

	private String encryptPayload(SecretKey key, String plaintext) throws Exception {
		byte[] iv = new byte[12];
		secureRandom.nextBytes(iv);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
		byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
		return encodeBytes(iv) + "." + encodeBytes(encrypted);
	}

	private String decryptPayload(SecretKey key, String encodedPayload) throws Exception {
		String[] parts = encodedPayload == null ? new String[0] : encodedPayload.split("\\.");
		if (parts.length != 2) {
			throw new IOException("Invalid encrypted payload");
		}
		byte[] iv = decodeBytes(parts[0]);
		byte[] encrypted = decodeBytes(parts[1]);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
		byte[] plain = cipher.doFinal(encrypted);
		return new String(plain, StandardCharsets.UTF_8);
	}

	private String signRequest(ConnectionRequest request, PrivateKey privateKey) throws Exception {
		return signPayload(canonicalRequest(request), privateKey);
	}

	private String signResponse(ConnectionResponse response, PrivateKey privateKey) throws Exception {
		return signPayload(canonicalResponse(response), privateKey);
	}

	private String signPayload(String payload, PrivateKey privateKey) throws Exception {
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initSign(privateKey, secureRandom);
		signature.update(payload.getBytes(StandardCharsets.UTF_8));
		return encodeBytes(signature.sign());
	}

	private void verifyIncomingRequestSignature(ConnectionRequest request) throws Exception {
		if (request.requesterRsaPublicKey == null || request.signature == null) {
			return;
		}
		PublicKey publicKey = decodeRsaPublicKey(request.requesterRsaPublicKey);
		boolean valid = verifySignature(canonicalRequest(request), request.signature, publicKey);
		if (!valid) {
			throw new SecurityException("Invalid connection request signature");
		}
	}

	private void verifyAcceptSignature(ConnectionResponse response) throws Exception {
		if (response.responderRsaPublicKey == null || response.signature == null) {
			return;
		}
		PublicKey publicKey = decodeRsaPublicKey(response.responderRsaPublicKey);
		boolean valid = verifySignature(canonicalResponse(response), response.signature, publicKey);
		if (!valid) {
			throw new SecurityException("Invalid connection accept signature");
		}
	}

	private boolean verifySignature(String payload, String signatureBase64, PublicKey publicKey) throws Exception {
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initVerify(publicKey);
		signature.update(payload.getBytes(StandardCharsets.UTF_8));
		return signature.verify(decodeBytes(signatureBase64));
	}

	private String canonicalRequest(ConnectionRequest request) {
		PeerIdentity p = request.requester == null ? new PeerIdentity() : request.requester;
		return safe(request.type) + '|' + safe(request.requestId) + '|' + safe(p.userId) + '|' + safe(p.username)
				+ '|' + safe(p.deviceName) + '|' + safe(p.ip) + '|' + p.tcpPort + '|' + safe(p.ssid)
				+ '|' + safe(request.requesterRsaPublicKey) + '|' + safe(request.requesterDhPublicKey)
				+ '|' + request.createdAt;
	}

	private String canonicalResponse(ConnectionResponse response) {
		PeerIdentity p = response.responder == null ? new PeerIdentity() : response.responder;
		return safe(response.type) + '|' + safe(response.requestId) + '|' + response.accepted + '|' + safe(response.reason)
				+ '|' + safe(p.userId) + '|' + safe(p.username) + '|' + safe(p.deviceName) + '|' + safe(p.ip)
				+ '|' + p.tcpPort + '|' + safe(p.ssid) + '|' + safe(response.responderRsaPublicKey)
				+ '|' + safe(response.responderDhPublicKey) + '|' + response.createdAt;
	}

	private String safe(String value) {
		return value == null ? "" : value;
	}
// for decoding the key
private String encodeKey(PublicKey publicKey) {
		return encodeBytes(publicKey.getEncoded());
	}
// decode the RSA public key
	private PublicKey decodeRsaPublicKey(String base64) throws Exception {
		byte[] data = decodeBytes(base64);
		return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(data));
	}
// for decoding the dh public key
private PublicKey decodeDhPublicKey(String base64) throws Exception {
		byte[] data = decodeBytes(base64);
		return KeyFactory.getInstance("DH").generatePublic(new X509EncodedKeySpec(data));
	}
// for encoding
	private String encodeBytes(byte[] bytes) {
		return Base64.encodeToString(bytes, Base64.NO_WRAP);
	}
// for decoding
	private byte[] decodeBytes(String base64) {
		return Base64.decode(base64, Base64.NO_WRAP);
	}
// it is for closing all the resorces to prevent memory leak and resources leak
	private void closeQuietly(Closeable closeable) {
		if (closeable == null) {
			return;
		}
		try {
			closeable.close();
		} catch (IOException ignored) {
		}
	}
// close the resorces to the client side who is like a first sender
	private void closeQuietly(Socket socket) {
		if (socket == null) {
			return;
		}
		try {
			socket.close();
		} catch (IOException ignored) {
		}
	}
//close the resources used in the client side which received the request to connect
	private void closeQuietly(ServerSocket socket) {
		if (socket == null) {
			return;
		}
		try {
			socket.close();
		} catch (IOException ignored) {
		}
	}
// close the connection
	private void closeQuietly(ActiveConnection connection) {
		if (connection == null) {
			return;
		}
		try {
			connection.close();
		} catch (IOException ignored) {
		}
	}
}
