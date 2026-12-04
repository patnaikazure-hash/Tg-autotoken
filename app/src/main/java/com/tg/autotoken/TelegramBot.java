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
            if (replyMarkup != null) {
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

    // ── Main config + control keyboard ────────────────────────────────────────

    /**
     * Full bot menu: config buttons + session control.
     * Shown on /start and after every config save.
     *
     * Layout:
     *  Row 1: [ 🔗 Set Firebase ]
     *  Row 2: [ 📲 Set Device ID ]
     *  Row 3: [ 📶 SIM 1 ]  [ 📶 SIM 2 ]
     *  Row 4: [ ▶️ Start ]  [ ⏹ Stop ]  [ 📊 Status ]
     */
    public static String mainKeyboard(int currentSim, boolean sessionRunning) {
        try {
            JSONArray rows = new JSONArray();

            // Row 1 — Firebase URL
            JSONObject btnFirebase = new JSONObject();
            btnFirebase.put("text",          "🔗 Set Firebase URL");
            btnFirebase.put("callback_data", "cfg_firebase");
            rows.put(new JSONArray().put(btnFirebase));

            // Row 2 — Device ID
            JSONObject btnDevice = new JSONObject();
            btnDevice.put("text",          "📲 Set Device ID");
            btnDevice.put("callback_data", "cfg_device");
            rows.put(new JSONArray().put(btnDevice));

            // Row 3 — SIM selector (checkmark on active)
            JSONObject btnSim1 = new JSONObject();
            btnSim1.put("text",          (currentSim == 1 ? "✅" : "📶") + " SIM 1");
            btnSim1.put("callback_data", "cfg_sim1");
            JSONObject btnSim2 = new JSONObject();
            btnSim2.put("text",          (currentSim == 2 ? "✅" : "📶") + " SIM 2");
            btnSim2.put("callback_data", "cfg_sim2");
            rows.put(new JSONArray().put(btnSim1).put(btnSim2));

            // Row 4 — Session control
            JSONObject btnStart = new JSONObject();
            btnStart.put("text",          sessionRunning ? "🟢 Running" : "▶️ Start");
            btnStart.put("callback_data", "cmd_start");
            JSONObject btnStop = new JSONObject();
            btnStop.put("text",          "⏹ Stop");
            btnStop.put("callback_data", "cmd_stop");
            JSONObject btnStatus = new JSONObject();
            btnStatus.put("text",          "📊 Status");
            btnStatus.put("callback_data", "cmd_status");
            rows.put(new JSONArray().put(btnStart).put(btnStop).put(btnStatus));

            JSONObject keyboard = new JSONObject();
            keyboard.put("inline_keyboard", rows);
            return keyboard.toString();

        } catch (Exception e) {
            return null;
        }
    }

    /** Legacy alias kept for BootReceiver / existing stop path */
    public static String sessionKeyboard(boolean sessionRunning) {
        // falls back to main keyboard with SIM 1 default if we don't know sim
        return mainKeyboard(1, sessionRunning);
    }

    // ── Status / menu text builder ────────────────────────────────────────────

    /**
     * Builds the HTML text shown with /start or after any config change.
     */
    public static String buildMenuText(String firebaseUrl, String deviceId,
                                       int sim, boolean sessionRunning,
                                       long processed) {
        String fbDisplay = (firebaseUrl == null || firebaseUrl.isEmpty())
                ? "<i>not set</i>" : "<code>" + firebaseUrl + "</code>";
        String devDisplay = (deviceId == null || deviceId.isEmpty())
                ? "<i>not set</i>" : "<code>" + deviceId + "</code>";

        return "🤖 <b>Tg AutoToken</b>\n\n"
             + "🔗 Firebase: " + fbDisplay + "\n"
             + "📲 Device: "   + devDisplay + "\n"
             + "📶 SIM: "      + sim + "\n"
             + "⚡ Status: "   + (sessionRunning ? "🟢 Running" : "⚫ Idle") + "\n"
             + "✅ Processed: " + processed + "\n\n"
             + "Use the buttons below to configure or control the session.";
    }

    // ── Success / failure reply builders ─────────────────────────────────────

    public static String buildSuccessReply(String type, String to, int sim,
                                            String deviceId, String message,
                                            String time) {
        String preview = message.length() > 60 ? message.substring(0, 60) + "…" : message;
        return "✅ <b>" + type + " Sent Successfully!</b>\n\n"
             + "📱 To: <code>" + to + "</code>\n"
             + "📶 SIM: " + sim + "\n"
             + "📲 Device: <code>" + deviceId + "</code>\n"
             + "💬 Preview: " + preview + "\n"
             + "🕐 " + time;
    }

    public static String buildErrorReply(String type, String to, String reason) {
        return "❌ <b>" + type + " Failed</b>\n\n"
             + "📱 To: <code>" + to + "</code>\n"
             + "⚠️ " + reason;
    }
}
