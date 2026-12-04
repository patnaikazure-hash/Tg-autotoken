package com.tg.autotoken;

import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class FirebaseHelper {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final OkHttpClient CLIENT = new OkHttpClient();

    /**
     * Writes an SMS command to:
     *   {firebaseUrl}/clients/{deviceId}/webhookEvent/sendSms.json
     *
     * Payload: { from, to, message, isSended: false }
     *
     * @return true on HTTP 2xx
     */
    public static boolean sendSmsCommand(String firebaseUrl, String deviceId,
                                         String to, String message, int sim)
            throws IOException {

        String url = buildUrl(firebaseUrl, deviceId);

        JSONObject payload = new JSONObject();
        try {
            payload.put("from",     sim);
            payload.put("to",       to);
            payload.put("message",  message);
            payload.put("isSended", false);
        } catch (Exception e) {
            throw new IOException("JSON build failed: " + e.getMessage());
        }

        RequestBody body = RequestBody.create(payload.toString(), JSON);
        Request request = new Request.Builder()
                .url(url)
                .put(body)
                .header("Content-Type", "application/json")
                .build();

        try (Response response = CLIENT.newCall(request).execute()) {
            return response.isSuccessful();
        }
    }

    /**
     * Reads /clients/{deviceId}/smsReceived from Firebase.
     * Returns the JSON object (push-key → entry), or null if absent/empty.
     */
    public static JSONObject readInbox(String firebaseUrl, String deviceId)
            throws IOException {
        String url = buildInboxUrl(firebaseUrl, deviceId);
        Request request = new Request.Builder().url(url).get().build();
        try (Response response = CLIENT.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return null;
            String body = response.body().string();
            if (body.equals("null") || body.isEmpty()) return null;
            return new JSONObject(body);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Deletes a single entry from /clients/{deviceId}/smsReceived/{key}.
     */
    public static void deleteInboxEntry(String firebaseUrl, String deviceId, String key) {
        try {
            // buildInboxUrl ends in smsReceived.json — trim .json, add /key.json
            String base   = buildInboxUrl(firebaseUrl, deviceId);
            String keyUrl = base.substring(0, base.length() - 5) + "/" + key + ".json";
            Request request = new Request.Builder().url(keyUrl).delete().build();
            try (Response response = CLIENT.newCall(request).execute()) { /* best-effort */ }
        } catch (Exception ignored) { }
    }

    // ── URL builder (mirrors bot-server.js getFirebaseWriteUrl) ──────────────

    static String buildUrl(String baseUrl, String deviceId) {
        // Strip trailing .json / query string / slash
        String clean = baseUrl
                .replaceAll("/\\.json(\\?.*)?$", "")
                .replaceAll("/$", "");

        String encodedDevice;
        try {
            encodedDevice = URLEncoder.encode(deviceId, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            encodedDevice = deviceId;
        }

        return clean + "/clients/" + encodedDevice + "/webhookEvent/sendSms.json";
    }

    /**
     * URL for the device's received-SMS inbox:
     *   {firebaseUrl}/profex_incoming/{deviceId}.json
     *
     * SAM Panel stores incoming SMS at this path (confirmed via /scanfb).
     * Each entry has: sender, text, time, rawTs
     */
    static String buildInboxUrl(String baseUrl, String deviceId) {
        String clean = baseUrl
                .replaceAll("/\\.json(\\?.*)?$", "")
                .replaceAll("/$", "");

        String encodedDevice;
        try {
            encodedDevice = URLEncoder.encode(deviceId, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            encodedDevice = deviceId;
        }

        return clean + "/profex_incoming/" + encodedDevice + ".json";
    }
}
