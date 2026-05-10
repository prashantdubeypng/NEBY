package com.example.neby.services;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import androidx.annotation.NonNull;

/***
 *
 */
public class CheckConnection {
    /**
     * @params(ConnectivityManager) it is the java API that used
     * to talk to Android system service for getting the info like the
     * network details
     */
    private final ConnectivityManager connectivityManager;
    /**
     * it is for the callback , when the network changes the os update the
     * App
     */
    private final ConnectivityManager.NetworkCallback networkCallback;
    private final NetworkConnectivityListener listener;

    public boolean isWifiConnected() {
        if (connectivityManager == null) {
            return false;
        }
        Network network = connectivityManager.getActiveNetwork();
        if (network == null) {
            return false;
        }
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    /**
     * it has two listener one network connected
     * one disconnected
     */
    public interface NetworkConnectivityListener {
        void onNetworkConnected();
        void onNetworkDisconnected();
    }

    public CheckConnection(Context context, NetworkConnectivityListener listener) {
        this.listener = listener;
        this.connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.networkCallback = createNetworkCallback();
    }

    private ConnectivityManager.NetworkCallback createNetworkCallback() {
        return new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                super.onAvailable(network);
                listener.onNetworkConnected();
            }

            @Override
            public void onLost(@NonNull Network network) {
                super.onLost(network);
                listener.onNetworkDisconnected();
            }

            @Override
            public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities networkCapabilities) {
                super.onCapabilitiesChanged(network, networkCapabilities);
                if (isNetworkAvailable(networkCapabilities)) {
                    listener.onNetworkConnected();
                } else {
                    listener.onNetworkDisconnected();
                }
            }
        };
    }

    private boolean isNetworkAvailable(NetworkCapabilities capabilities) {
        return capabilities != null &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    public void startMonitoring() {
        if (connectivityManager != null) {
            NetworkRequest networkRequest = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            connectivityManager.registerNetworkCallback(networkRequest, networkCallback);
        }
    }

    public void stopMonitoring() {
        if (connectivityManager != null) {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        }
    }

    public boolean isNetworkConnected() {
        if (connectivityManager == null) {
            return false;
        }
        Network network = connectivityManager.getActiveNetwork();
        if (network == null) {
            return false;
        }
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return isNetworkAvailable(capabilities);
    }
    public String getActiveNetworkType(){
        if (connectivityManager == null) {
            return "No Network";
        }
        Network network = connectivityManager.getActiveNetwork();
        if (network == null) {
            return "No Network";
        }
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        if (capabilities != null) {
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return "WiFi";
            } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                return "Cellular";
            } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return "Ethernet";
            }
        }
        return "No Network";
    }
}