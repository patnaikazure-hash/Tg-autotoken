package com.tg.autotoken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class TelegramBot {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build();

    private final String token;
    private final String apiBase;

    public TelegramBot(String token) {
        this.token   = token;
        this.apiBase = "https://api.telegram.org/bot" + token;
    }

    // ── getUpdates ────────────────────────────────────────────────────────────

    public JSONArray getUpdates(long offset, int timeout) {
        try {
            String url = apiBase + "/getUpdates?offset=" + offset
                    + "&timeout=" + timeout + "&limit=10";
            Request request = new Request.Builder().url(url).get().build();
            try (Response response = CLIENT.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) return new JSONArray();
                JSONObject json = new JSONObject(response.body().string());
                if (json.optBoolean("ok")) return json.getJSONArray("result");
            }
        } catch (Exception ignored) { }
        return new JSONArray();
    }

    // ── sendMessage ───────────────────────────────────────────────────────────

    public boolean sendMessage(String chatId, String text) {
        return sendMessage(chatId, text, null);
    }

    public boolean sendMessage(String chatId, String text, String replyMarkup) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("chat_id",    chatId);
            payload.put("text",       text);
            payload.put("parse_mode", "HTML");
            if (replyMarkup != null && !replyMarkup.isEmpty()) {
                // Works for both ReplyKeyboardMarkup and InlineKeyboardMarkup
                payload.put("reply_markup", new JSONObject(replyMarkup));
            }

            RequestBody body = RequestBody.create(payload.toString(), JSON);
            Request request = new Request.Builder()
                    .url(apiBase + "/sendMessage")
                    .post(body)
                    .header("Content-Type", "application/json")
                    .build();

            try (Response response = CLIENT.newCall(request).execute()) {
                return response.isSuccessful();
            }
        } catch (Exception e) {
            return false;
        }
    }

    // ── answerCallbackQuery ───────────────────────────────────────────────────

    public void answerCallback(String callbackQueryId, String text) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("callback_query_id", callbackQueryId);
            if (text != null) payload.put("text", text);

            RequestBody body = RequestBody.create(payload.toString(), JSON);
            Request request = new Request.Builder()
                    .url(apiBase + "/answerCallbackQuery")
                    .post(body)
                    .header("Content-Type", "application/json")
                    .build();

            CLIENT.newCall(request).execute().close();
        } catch (Exception ignored) { }
    }

    // ── Reply keyboard (bottom tray, like Fanta bot) ─────────────────────────

    /**
     * Returns a ReplyKeyboardMarkup JSON string — the persistent button tray.
     *
     *  Row 1: [ 🔥 Add Firebase ]  [ 📢 Add Channel ]
     *  Row 2: [ 📲 Set Device ID ] [ 📶 SIM 1 / SIM 2  ]
     *  Row 3: [        ▶️ Start Session               ]
     *  Row 4: [ 📊 Status ]        [ 🗑️ Delete Firebase ]
     *  Row 5: [            📖 Guide                   ]
     */
    public static String mainKeyboard(int currentSim, boolean sessionRunning) {
        try {
            JSONArray rows = new JSONArray();

            // Row 1 — Firebase + Channel
            rows.put(new JSONArray()
                    .put(btn("🔥 Add Firebase"))
                    .put(btn("📢 Add Channel")));

            // Row 2 — Device ID + SIM toggle
            String simLabel = currentSim == 2 ? "📶 SIM 2 ✅" : "📶 SIM 1 ✅";
            rows.put(new JSONArray()
                    .put(btn("📲 Set Device ID"))
                    .put(btn(simLabel)));

            // Row 3 — Start / Stop session
            String sessionBtn = sessionRunning ? "⏹ Stop Session" : "▶️ Start Session";
            rows.put(new JSONArray()
                    .put(btn(sessionBtn)));

            // Row 4 — Status + Delete Firebase
            rows.put(new JSONArray()
                    .put(btn("📊 Status"))
                    .put(btn("🗑️ Delete Firebase")));

            // Row 5 — Guide
            rows.put(new JSONArray()
                    .put(btn("📖 Guide")));

            JSONObject keyboard = new JSONObject();
            keyboard.put("keyboard",          rows);
            keyboard.put("resize_keyboard",   true);
            keyboard.put("one_time_keyboard", false);
            keyboard.put("persistent",        true);
            return keyboard.toString();

        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject btn(String text) throws Exception {
        JSONObject b = new JSONObject();
        b.put("text", text);
        return b;
    }

    /** Legacy alias — keeps BootReceiver / stop path working */
    public static String sessionKeyboard(boolean sessionRunning) {
        return mainKeyboard(1, sessionRunning);
    }

    // ── Status / menu text builder ────────────────────────────────────────────

    /**
     * Builds the HTML text shown with /start or after any config change.
     */
    public static String buildMenuText(String firebaseUrl, String deviceId,
                                       int sim, boolean sessionRunning,
                                       long processed) {
        return buildMenuText(firebaseUrl, deviceId, null, sim, sessionRunning, processed);
    }

    public static String buildMenuText(String firebaseUrl, String deviceId,
                                       String channelId,
                                       int sim, boolean sessionRunning,
                                       long processed) {
        String fbDisplay = (firebaseUrl == null || firebaseUrl.isEmpty())
                ? "❌ <i>not set</i>" : "✅ <code>" + firebaseUrl + "</code>";
        String devDisplay = (deviceId == null || deviceId.isEmpty())
                ? "❌ <i>not set</i>" : "✅ <code>" + deviceId + "</code>";
        boolean chLinked = channelId != null && !channelId.isEmpty();
        String chDisplay = chLinked
                ? "✅ Connected — <code>" + channelId + "</code>"
                : "❌ Not linked — tap 📢 Add Channel";

        return "🤖 <b>Tg AutoToken</b>\n\n"
             + "🔗 Firebase: " + fbDisplay + "\n"
             + "📲 Device: "   + devDisplay + "\n"
             + "📢 Channel: "  + chDisplay + "\n"
             + "📶 SIM: "      + sim + "\n"
             + "⚡ Status: "   + (sessionRunning ? "🟢 Running" : "⚫ Idle") + "\n"
             + "✅ Processed: " + processed + "\n\n"
             + (chLinked
                ? "📥 Tokens posted to channel → auto-forwarded to Firebase.\n"
                  + "Results sent to your DM.\n\n"
                : "")
             + "Use the buttons below to configure or control the session.";
    }

    // ── Success / failure reply builders ─────────────────────────────────────

    public static String buildSuccessReply(String type, String to, int sim,
                                            String deviceId, String message,
                                            String time, long totalProcessed) {
        // Extract speed (ms) from time string like "14:32:01 (34ms)"
        String speed = "—";
        int msStart = time.lastIndexOf('(');
        int msEnd   = time.lastIndexOf(')');
        if (msStart >= 0 && msEnd > msStart) {
            speed = time.substring(msStart + 1, msEnd);
        }

        String delivers = totalProcessed + "x delivered ✓✓✓";

        return "<code>━━━━━━━━━━━━━━━━━━━━━━</code>\n"
             + "   ✅  <b>DISPATCH SUCCESS</b>\n"
             + "<code>━━━━━━━━━━━━━━━━━━━━━━</code>\n"
             + "📨  To      : <code>" + to + "</code>\n"
             + "💬  Message : <code>" + message + "</code>\n"
             + "📡  Via     : SIM " + sim + "\n"
             + "⚡  Speed   : " + speed + "\n"
             + "🔁  Sends   : " + delivers + "\n";
    }

    /** Back-compat overload without totalProcessed */
    public static String buildSuccessReply(String type, String to, int sim,
                                            String deviceId, String message,
                                            String time) {
        return buildSuccessReply(type, to, sim, deviceId, message, time, 0);
    }

    public static String buildErrorReply(String type, String to, String reason) {
        return "<code>━━━━━━━━━━━━━━━━━━━━━━</code>\n"
             + "   ❌  <b>DISPATCH FAILED</b>\n"
             + "<code>━━━━━━━━━━━━━━━━━━━━━━</code>\n"
             + "📨  To      : <code>" + to + "</code>\n"
             + "⚠️  Reason  : " + reason + "\n";
    }
}
