package com.example.neby;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

public final class UserPrefs {

    private static final String PREFS_NAME = "neby_prefs";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_USERID = "userid";

    private UserPrefs() {
    }

    public static String getUsername(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USERNAME, "");
    }

    public static String getUserId(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USERID, "");
    }

    public static boolean hasUsername(Context context) {
        String username = getUsername(context);
        return username != null && !username.trim().isEmpty();
    }

    public static boolean hasUserId(Context context) {
        String userId = getUserId(context);
        return userId != null && !userId.trim().isEmpty();
    }

    /**
     * Saves username and generates a permanent userId once.
     * userId format: username-prefix + UUID fragment
     * Example: "RaviShar-3f7a91c2"
     */
    public static boolean saveUsernameAndUserId(Context context, String username) {
        if (hasUsername(context)) {
            return false;
        }

        String cleanUsername = username == null ? "" : username.trim();
        if (cleanUsername.isEmpty()) {
            return false;
        }

        // Extract alphanumeric from username for the prefix
        String shortName = cleanUsername.replaceAll("[^a-zA-Z0-9]", "");
        if (shortName.length() > 8) {
            shortName = shortName.substring(0, 8);
        }
        if (shortName.isEmpty()) {
            shortName = "user";
        }

        // Generate unique UUID fragment
        String uuidPart = UUID.randomUUID().toString().substring(0, 8);
        String userId = shortName + "-" + uuidPart;

        // Store both username and userId
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_USERNAME, cleanUsername)
                .putString(KEY_USERID, userId)
                .apply();

        return true;
    }
}
