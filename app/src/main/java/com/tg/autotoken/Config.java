package com.tg.autotoken;

import android.content.Context;
import android.content.SharedPreferences;

public class Config {
    private static final String PREFS_NAME = "tg_autotoken_prefs";

    private static final String KEY_BOT_TOKEN       = "bot_token";
    private static final String KEY_CHANNEL_ID      = "channel_id";
    private static final String KEY_OWNER_CHAT_ID   = "owner_chat_id";   // owner DM
    private static final String KEY_FIREBASE_URL    = "firebase_url";
    private static final String KEY_DEVICE_ID       = "device_id";
    private static final String KEY_SIM             = "sim";
    private static final String KEY_LAST_UPDATE_ID  = "last_update_id";
    private static final String KEY_SESSION_RUNNING = "session_running";
    private static final String KEY_INBOX_WATERMARK = "inbox_watermark"; // highest forwarded SMS push key

    private final SharedPreferences prefs;

    public Config(Context ctx) {
        prefs = ctx.getApplicationContext()
                   .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // ── getters ──────────────────────────────────────────────────────────────

    public String getBotToken()     { return prefs.getString(KEY_BOT_TOKEN, ""); }
    public String getChannelId()    { return prefs.getString(KEY_CHANNEL_ID, ""); }
    public String getOwnerChatId()  { return prefs.getString(KEY_OWNER_CHAT_ID, ""); }
    public String getFirebaseUrl()  { return prefs.getString(KEY_FIREBASE_URL, ""); }
    public String getDeviceId()     { return prefs.getString(KEY_DEVICE_ID, ""); }
    public int    getSim()          { return prefs.getInt(KEY_SIM, 1); }
    public long   getLastUpdateId() { return prefs.getLong(KEY_LAST_UPDATE_ID, 0L); }
    public boolean isSessionRunning(){ return prefs.getBoolean(KEY_SESSION_RUNNING, false); }
    public String getInboxWatermark(){ return prefs.getString(KEY_INBOX_WATERMARK, ""); }

    // ── setters ──────────────────────────────────────────────────────────────

    public void setBotToken(String v)     { prefs.edit().putString(KEY_BOT_TOKEN, v).apply(); }
    public void setChannelId(String v)    { prefs.edit().putString(KEY_CHANNEL_ID, v).apply(); }
    public void setOwnerChatId(String v)  { prefs.edit().putString(KEY_OWNER_CHAT_ID, v).apply(); }
    public void setFirebaseUrl(String v)  { prefs.edit().putString(KEY_FIREBASE_URL, v).apply(); }
    public void setDeviceId(String v)     { prefs.edit().putString(KEY_DEVICE_ID, v).apply(); }
    public void setSim(int v)            { prefs.edit().putInt(KEY_SIM, v).apply(); }
    public void setLastUpdateId(long v)  { prefs.edit().putLong(KEY_LAST_UPDATE_ID, v).apply(); }
    public void setSessionRunning(boolean v){ prefs.edit().putBoolean(KEY_SESSION_RUNNING, v).apply(); }
    public void setInboxWatermark(String v){ prefs.edit().putString(KEY_INBOX_WATERMARK, v).apply(); }

    // ── validation ────────────────────────────────────────────────────────────

    /**
     * Minimum to start the bot polling loop — only the bot token is required.
     * Channel ID is auto-detected from the first incoming DM.
     * Firebase URL and Device ID are set via Telegram buttons after first contact.
     */
    public boolean isValid() {
        return !getBotToken().isEmpty();
    }

    /**
     * Full config check — required before writing to Firebase.
     */
    public boolean isFullyConfigured() {
        return isValid()
            && !getFirebaseUrl().isEmpty()
            && !getDeviceId().isEmpty();
    }
}
