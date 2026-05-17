package com.example.neby.services;
import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.util.Log;
import com.example.neby.UserPrefs;
import com.google.gson.Gson;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @author prashant Dubey
 * @createdAt 13/05/2026
 * This class is responseble for broadcasting and listening the udp message, so all the devices
 * can know which devices are connected to the same network,
 * It is listening and sending the data on th eport 50000, and it also manage the peers, if there is no more broadcast from the device it will
 * listen on the port 50000 and delete the old and unactive peers.
 */
public class UdpDiscoveryService {
    public static final int DISCOVERY_PORT = 50000;
    public static final int DEFAULT_TCP_PORT = 50001;
    public static final int DEFAULT_FILE_PORT = 50002;
    private static final String TAG = "UdpDiscoveryService";
    private static final String TYPE_ANNOUNCE = "announce";
    private static final long ANNOUNCE_INTERVAL_MS = 4000L;
    private static final long STALE_AFTER_MS = 15000L;
    private static final long CLEANUP_INTERVAL_MS = 5000L;
    public interface DiscoveryListener {
        void onPeersChanged(List<PeerDevice> peers);
        void onStatusChanged(String message);
        void onError(Exception e);
    }
    private static class AnnouncementMessage {
        String type, userId, username, deviceName, ip, ssid, gatewayIp, subnetMask;
        int tcpPort;
        int filePort;
        long lastSeen;
    }
    private final Context appContext;
    private final DeviceInfo deviceInfo;
    private final RouterInfo routerInfo;
    /**
     * it is the interface that we need to implement its functions
     */
    private final DiscoveryListener listener;
    /**
     * we are using the Gson because it is thread safe so multiple thread can use that
     * instance only. its main purpose is to convert the java Object to JSON that is serilization and from JSON to a java object deserilization.
     * // serializes target to JSON
     *   MyType target2 = gson.fromJson(json, MyType.class); // deserializes JSON into target2
     */
    private final Gson gson = new Gson();
    /**
     * each device has its own data about its peer devices
     */
    private final Map<String, PeerDevice> peers = new ConcurrentHashMap<>();
    /**
     * it is basically a thread safe Boolean that we used when multiple
     * threads update the same value at the time.
     */
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final int localTcpPort;
    private final int localFilePort;
    /**
     * it is the services that help use to run some function
     * in a delay or periodically in time.
     * we are going to use that to send our details like we are still
     * connected to the same network so other devices get an update that we are connected an
     *-d, we are ready to communicate.
     */
    private ScheduledExecutorService scheduler;
    /**
     * We use the ExecutorService library in Java primarily to
     * simplify thread management and improve application
     * performance by reusing threads.
     * An Executor that provides methods to manage termination
     * and methods that can produce a Future for tracking progress
     * of one or more asynchronous tasks.
     * An ExecutorService can be shut down, which will cause it
     * to reject new tasks. Two different methods are provided for
     * shutting down an ExecutorService. The shutdown() method will
     * allow previously submitted tasks to execute before terminating,
     * while the shutdownNow() method prevents waiting tasks from
     * starting and attempts to stop currently executing tasks.
     * Upon termination, an executor has no tasks actively executing,
     * no tasks awaiting execution, and no new tasks can be
     * submitted. An unused ExecutorService should be shut down
     * to allow reclamation of its resources.
     */
    private ExecutorService receiverExecutor;
    /**
     * it is used to send and receive the broadcast packets, through the udp
     */
    private DatagramSocket receiveSocket;
    /**
     * we know that the os blocks the packets that are not specific for
     * the ip of the devices, but by that lock we tell that we are allowing
     * to get all the incoming packets to the applications.
     * we are using that because we have to receive all the packets
     * sent to that router through the same connected device so
     * we can know who is online or not and get connected to that device
     * through broadcast packets.
     * DrawBack: if we allow that all packets can be received, then the battery life is draining fast,
     * so we need to manage that also. And we have to lock.release() when the application is destroyed.
     */
    private WifiManager.MulticastLock multicastLock;

    /**
     * Constructor for the making the instance of udp discovery service
     * @param context
     * @param listener
     */
    public UdpDiscoveryService(Context context, DiscoveryListener listener) {
        this(context, listener, DEFAULT_TCP_PORT, DEFAULT_FILE_PORT);
    }

    /**
     *
     * @param context
     * @param listener
     * @param localTcpPort it is the port through which the user will get connected to other devices.
     */
    public UdpDiscoveryService(Context context, DiscoveryListener listener, int localTcpPort) {
        this(context, listener, localTcpPort, DEFAULT_FILE_PORT);
    }

    public UdpDiscoveryService(Context context, DiscoveryListener listener, int localTcpPort, int localFilePort) {
        this.appContext = context.getApplicationContext();
        this.deviceInfo = new DeviceInfo(appContext);
        this.routerInfo = new RouterInfo(appContext);
        this.listener = listener;
        this.localTcpPort = localTcpPort;
        this.localFilePort = localFilePort;
    }
    public int getLocalTcpPort() { return localTcpPort; }
    public int getLocalFilePort() { return localFilePort; }

    /** It is comparing all the @peers names and sort and return it.
     * Steps:
     * making the carbon copy of the peers of the same network
     * comparing it using the and doing it in inplace
     *
     * @return  new sorted list of peers
     */
    public List<PeerDevice> getPeersSnapshot() {
        List<PeerDevice> list = new ArrayList<>(peers.values());
        Collections.sort(list, new Comparator<PeerDevice>() {
            @Override public int compare(PeerDevice a, PeerDevice b) {
                String la = a.username == null ? "" : a.username;
                String lb = b.username == null ? "" : b.username;
                return la.compareToIgnoreCase(lb);
            }
        });
        return list;
    }

    /**
     * @start
     * it is the method that starts the discovery of the peers, I have made it synchronized
     * because if two threads executed for a single method start, it will send two broadcast packets,
     * and it will bring the race condition.
     * @return true if the udp discovery service is already running, false otherwise.
     */
    public synchronized boolean start() {
        if (running.get()) return true;
//        check is the device is connected to the Wi-Fi or not before sending the packets.
        if (!routerInfo.isWifiConnected()) { notifyStatus("UDP discovery not started: Wi-Fi disconnected"); return false; }
//here we get the unique id and username of the user that was given to the users during the signup
        String userId = UserPrefs.getUserId(appContext);
        String username = UserPrefs.getUsername(appContext);
//        if not found return false, that means discovering not started.
        if (isBlank(userId) || isBlank(username)) { notifyStatus("UDP discovery not started: username/userId missing"); return false; }
//        make the flag up so no new thread executes that again until this thread frees that function
        running.set(true);
//        now every device can get all the packets that come from the router
        acquireMulticastLock();
//        to throw these, we are making the thread pool of 2 that will use to send the broadcast message, because
//        we need to use one for broadcast and one for cleanup
        scheduler = Executors.newScheduledThreadPool(2);
//        only one task is executed at a time, and if one task fails new thread take its place and tasks execution starts
        receiverExecutor = Executors.newSingleThreadExecutor();
//        start the loop to listen on the port for the broadcast message
        receiverExecutor.execute(this::receiveLoop);
/**
 * with the old code, of the using the scheduleAtFixedRate, it does what that, when the application is get stuck in the
 * background then os, stop all the thread, and when the app gets the resources, it will try to catch, for these
 * it will spam the broadcast message, cleanup. so, I used the scheduleWithFixedDelay; that way we run in the intervals
 * there is no catch like thing.
 */
//for broadcast message in the 4s interval
        scheduler.scheduleWithFixedDelay(this::broadcastSafe, 0L, ANNOUNCE_INTERVAL_MS, TimeUnit.MILLISECONDS);
//        for cleanup
        scheduler.scheduleWithFixedDelay(this::cleanupSafe, CLEANUP_INTERVAL_MS, CLEANUP_INTERVAL_MS, TimeUnit.MILLISECONDS);
        notifyStatus("UDP discovery started");
        return true;
    }
    public synchronized void stop() {
//        mark the flag as false that discovering is now stop, if new thread needs it can start
        if (!running.getAndSet(false)) return;
        if (receiveSocket != null) { receiveSocket.close(); receiveSocket = null; }
        if (scheduler != null) { scheduler.shutdownNow(); scheduler = null; }
        if (receiverExecutor != null) { receiverExecutor.shutdownNow(); receiverExecutor = null; }
        releaseMulticastLock();
        peers.clear();
        notifyPeersChanged();
        notifyStatus("UDP discovery stopped");
    }

    /**
     * listen on the port for the broadcast message
     */
    private void receiveLoop() {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.setBroadcast(true);
            socket.bind(new InetSocketAddress(DISCOVERY_PORT));
            socket.setSoTimeout(1000);
            receiveSocket = socket;
            byte[] buffer = new byte[4096];
            while (running.get()) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try { socket.receive(packet); handlePacket(packet); }
                catch (SocketTimeoutException ignored) { }
            }
        } catch (Exception e) {
            if (running.get()) { Log.e(TAG, "receiveLoop failed", e); notifyError(e); }
        } finally {
            if (socket != null && !socket.isClosed()) socket.close();
        }
    }

    /**
     * decrypted the packet and get all the data from the received data and save the data in the class peers
     * and add in the list
     * @param packet
     */
    private void handlePacket(DatagramPacket packet) {
        try {
            String json = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
            AnnouncementMessage m = gson.fromJson(json, AnnouncementMessage.class);
            if (m == null || !TYPE_ANNOUNCE.equals(m.type)) return;
            String localUserId = UserPrefs.getUserId(appContext);
            String localIp = deviceInfo.getIPAddress(true);
            String localSsid = routerInfo.isWifiConnected() ? routerInfo.getRouterDetails().ssid : null;
            if (m.userId != null && m.userId.equals(localUserId)) return;
            if (!isBlank(localIp) && !"Unknown".equalsIgnoreCase(localIp) && m.ip != null && m.ip.equals(localIp)) return;
            if (!isBlank(localSsid) && !isBlank(m.ssid) && !localSsid.equals(m.ssid)) return;
            PeerDevice peer = new PeerDevice();
            peer.userId = m.userId;
            peer.username = m.username;
            peer.deviceName = m.deviceName;
            peer.ip = !isBlank(m.ip) ? m.ip : packet.getAddress().getHostAddress();
            peer.tcpPort = m.tcpPort > 0 ? m.tcpPort : DEFAULT_TCP_PORT;
            peer.filePort = m.filePort > 0 ? m.filePort : DEFAULT_FILE_PORT;
            peer.ssid = m.ssid;
            peer.gatewayIp = m.gatewayIp;
            peer.subnetMask = m.subnetMask;
            peer.lastSeen = System.currentTimeMillis();
            peer.sourceAddress = packet.getAddress() != null ? packet.getAddress().getHostAddress() : null;
            String key = peer.peerKey();
            PeerDevice old = peers.put(key, peer);
            if (!samePeer(old, peer)) notifyPeersChanged();
        } catch (Exception e) {
            Log.e(TAG, "handlePacket failed", e);
            notifyError(e);
        }
    }

    /**
     * broadcast the message to all the devices connected to the same Wi-Fi
     */
    private void broadcastSafe() {
        try { broadcastAnnouncement(); }
        catch (Exception e) { Log.e(TAG, "broadcastAnnouncement failed", e); notifyError(e); }
    }
    private void broadcastAnnouncement() throws IOException {
        if (!running.get() || !routerInfo.isWifiConnected()) return;
        String userId = UserPrefs.getUserId(appContext);
        String username = UserPrefs.getUsername(appContext);
        if (isBlank(userId) || isBlank(username)) return;
        DeviceInfo.DeviceDetails device = deviceInfo.getDeviceDetails();
        if (device == null || isBlank(device.ipAddress) || "Unknown".equalsIgnoreCase(device.ipAddress)) {
            notifyStatus("UDP discovery skipped: device IP unknown");
            return;
        }
        RouterInfo.RouterDetails router = routerInfo.getRouterDetails();
        AnnouncementMessage m = new AnnouncementMessage();
        m.type = TYPE_ANNOUNCE;
        m.userId = userId;
        m.username = username;
        m.deviceName = Build.MODEL;
        m.ip = device.ipAddress;
        m.tcpPort = localTcpPort;
        m.filePort = localFilePort;
        m.ssid = router.ssid;
        m.gatewayIp = router.gatewayIP;
        m.subnetMask = router.subnet;
        m.lastSeen = System.currentTimeMillis();
        byte[] data = gson.toJson(m).getBytes(StandardCharsets.UTF_8);
        String broadcastAddress = calculateBroadcastAddress(router.gatewayIP, router.subnet);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            DatagramPacket packet = new DatagramPacket(data, data.length, InetAddress.getByName(broadcastAddress), DISCOVERY_PORT);
            socket.send(packet);
        }
    }

    /**
     * delete the peers that have not shared their new packet for 15 seconds.
     */
    private void cleanupSafe() {
        try {
            long cutoff = System.currentTimeMillis() - STALE_AFTER_MS;
            boolean changed = false;
            for (Map.Entry<String, PeerDevice> entry : new ArrayList<>(peers.entrySet())) {
                PeerDevice peer = entry.getValue();
                if (peer != null && peer.lastSeen > 0 && peer.lastSeen < cutoff) {
                    peers.remove(entry.getKey());
                    changed = true;
                }
            }
            if (changed) notifyPeersChanged();
        } catch (Exception e) {
            Log.e(TAG, "cleanup failed", e);
            notifyError(e);
        }
    }

    /**
     * making the broadcastAddress with the @gatewayIp and @subnetMask
     * so each device can get the broadcast packets from the router.
     * only ip address cannot help to transfer the packet to each devices so we need to
     * add the subnet
     * @param gatewayIp
     * @param subnetMask
     * @return
     */
    private String calculateBroadcastAddress(String gatewayIp, String subnetMask) {
        try {
            if (isBlank(gatewayIp) || isBlank(subnetMask)) return "255.255.255.255";
            int gateway = ipToInt(gatewayIp);
            int mask = ipToInt(subnetMask);
            return intToIp((gateway & mask) | ~mask);
        } catch (Exception e) {
            return "255.255.255.255";
        }
    }

    private static int ipToInt(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) throw new IllegalArgumentException("Invalid IPv4: " + ip);
        int result = 0;
        for (String part : parts) result = (result << 8) | (Integer.parseInt(part.trim()) & 0xFF);
        return result;
    }
    private static String intToIp(int ip) {
        return (ip & 0xFF) + "." + ((ip >>> 8) & 0xFF) + "." + ((ip >>> 16) & 0xFF) + "." + ((ip >>> 24) & 0xFF);
    }

    /**
     * that help the device to allow all the incoming packets, no block of the packet that's
     * address is not specific
     */
    private void acquireMulticastLock() {
        try {
            WifiManager wifiManager = (WifiManager) appContext.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifiManager != null && multicastLock == null) {
                multicastLock = wifiManager.createMulticastLock("neby_udp_discovery_lock");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not acquire multicast lock", e);
        }
    }

    /**
     * it is used to release the lock, so after that device again going to block the packets that don't have the
     * specific ip of the device.
     * it is going to use when we need to stop the broadcast, and receiving the packets means when we destroyed the app
     */
    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        } catch (Exception e) {
            Log.w(TAG, "Could not release multicast lock", e);
        } finally {
            multicastLock = null;
        }
    }
    private void notifyPeersChanged() {
        if (listener != null) listener.onPeersChanged(getPeersSnapshot());
    }
    private void notifyStatus(String message) {
        Log.d(TAG, message);
        if (listener != null) listener.onStatusChanged(message);
    }
    private void notifyError(Exception e) {
        if (listener != null) listener.onError(e);
    }

    /**
     * compare the new incoming peer to the records in the HashMap
     * @param a
     * @param b
     * @return
     */
    private boolean samePeer(PeerDevice a, PeerDevice b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return safeEquals(a.userId, b.userId)
                && safeEquals(a.username, b.username)
                && safeEquals(a.deviceName, b.deviceName)
                && safeEquals(a.ip, b.ip)
                && a.tcpPort == b.tcpPort
                && a.filePort == b.filePort
                && safeEquals(a.ssid, b.ssid)
                && safeEquals(a.gatewayIp, b.gatewayIp)
                && safeEquals(a.subnetMask, b.subnetMask);
    }
    private boolean safeEquals(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
