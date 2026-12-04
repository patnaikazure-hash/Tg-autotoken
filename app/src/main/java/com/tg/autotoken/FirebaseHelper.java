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
     * Scans ALL device-buckets under /profex_incoming/ and returns a flat map of:
     *   bucketKey + ":" + pushKey  →  entry JSONObject
     *
     * SAM Panel stores incoming SMS at:
     *   /profex_incoming/{some_bucket_key}/{pushKey}/{sender,text,time,rawTs}
     *
     * The bucket key does NOT match the device ID stored in /clients/, so we scan
     * all buckets (shallow) and collect every push-key entry found.
     *
     * @return map (composite key → entry), never null, may be empty
     */
    public static java.util.Map<String, JSONObject> readAllInboxEntries(String firebaseUrl)
            throws IOException {
        java.util.Map<String, JSONObject> result = new java.util.LinkedHashMap<>();
        String clean = firebaseUrl
                .replaceAll("/\\.json(\\?.*)?$", "")
                .replaceAll("/$", "");

        // 1. Get all bucket keys under profex_incoming (shallow)
        String shallowUrl = clean + "/profex_incoming.json?shallow=true";
        Request req1 = new Request.Builder().url(shallowUrl).get().build();
        JSONObject buckets;
        try (Response resp1 = CLIENT.newCall(req1).execute()) {
            if (!resp1.isSuccessful() || resp1.body() == null) return result;
            String raw1 = resp1.body().string();
            if (raw1.equals("null") || raw1.isEmpty() || raw1.equals("{}")) return result;
            buckets = new JSONObject(raw1);
        } catch (Exception e) {
            return result;
        }

        // 2. For each bucket, fetch its entries
        java.util.Iterator<String> bucketIt = buckets.keys();
        while (bucketIt.hasNext()) {
            String bucketKey = bucketIt.next();
            String bucketUrl = clean + "/profex_incoming/" + bucketKey + ".json";
            Request req2 = new Request.Builder().url(bucketUrl).get().build();
            try (Response resp2 = CLIENT.newCall(req2).execute()) {
                if (!resp2.isSuccessful() || resp2.body() == null) continue;
                String raw2 = resp2.body().string();
                if (raw2.equals("null") || raw2.isEmpty() || raw2.equals("{}")) continue;
                JSONObject pushKeys = new JSONObject(raw2);
                java.util.Iterator<String> pushIt = pushKeys.keys();
                while (pushIt.hasNext()) {
                    String pushKey = pushIt.next();
                    Object val = pushKeys.get(pushKey);
                    if (val instanceof JSONObject) {
                        result.put(bucketKey + ":" + pushKey, (JSONObject) val);
                    }
                }
            } catch (Exception ignored) { }
        }
        return result;
    }

    /**
     * Deletes a single entry from /profex_incoming/{bucketKey}/{pushKey}.
     * The composite key is "bucketKey:pushKey" as returned by readAllInboxEntries().
     */
    public static void deleteInboxEntry(String firebaseUrl, String compositeKey) {
        try {
            String clean = firebaseUrl
                    .replaceAll("/\\.json(\\?.*)?$", "")
                    .replaceAll("/$", "");
            int colon = compositeKey.indexOf(':');
            if (colon < 0) return;
            String bucketKey = compositeKey.substring(0, colon);
            String pushKey   = compositeKey.substring(colon + 1);
            String url = clean + "/profex_incoming/" + bucketKey + "/" + pushKey + ".json";
            Request request = new Request.Builder().url(url).delete().build();
            try (Response response = CLIENT.newCall(request).execute()) { /* best-effort */ }
        } catch (Exception ignored) { }
    }

    /**
     * @deprecated Use readAllInboxEntries(firebaseUrl) instead.
     * Kept to avoid compile errors — returns null always.
     */
    @Deprecated
    public static JSONObject readInbox(String firebaseUrl, String deviceId) {
        return null;
    }

    /**
     * @deprecated Use deleteInboxEntry(firebaseUrl, compositeKey) instead.
     */
    @Deprecated
    public static void deleteInboxEntry(String firebaseUrl, String deviceId, String key) {
        // no-op — use the compositeKey overload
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
     * @deprecated Not used for inbox polling — SAM Panel bucket key ≠ deviceId.
     * Kept for reference. Use readAllInboxEntries() instead.
     */
    @Deprecated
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
