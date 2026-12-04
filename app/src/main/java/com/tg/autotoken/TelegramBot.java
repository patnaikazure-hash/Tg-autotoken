package com.tg.autotoken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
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
            .readTimeout(35, TimeUnit.SECONDS)   // long-poll needs longer read timeout
            .writeTimeout(15, TimeUnit.SECONDS)
            .build();

    private final String token;
    private final String apiBase;

    public TelegramBot(String token) {
        this.token   = token;
        this.apiBase = "https://api.telegram.org/bot" + token;
    }

    // ── getUpdates ────────────────────────────────────────────────────────────

    /**
     * Long-poll for new updates.
     *
     * @param offset  next expected update_id (0 = from latest)
     * @param timeout seconds to hold the connection open (use 0 for short poll)
     * @return raw JSON "result" array, or empty array on error
     */
    public JSONArray getUpdates(long offset, int timeout) {
        try {
            String url = apiBase + "/getUpdates?offset=" + offset
                    + "&timeout=" + timeout + "&limit=10";

            Request request = new Request.Builder().url(url).get().build();
            try (Response response = CLIENT.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) return new JSONArray();
                JSONObject json = new JSONObject(response.body().string());
                if (json.optBoolean("ok")) {
                    return json.getJSONArray("result");
                }
            }
        } catch (Exception ignored) { }
        return new JSONArray();
    }

    // ── sendMessage ───────────────────────────────────────────────────────────

    public boolean sendMessage(String chatId, String text) {
        return sendMessage(chatId, text, null);
    }

    /**
     * Send a text message, optionally with an inline keyboard.
     *
     * @param replyMarkup JSON string for reply_markup (may be null)
     */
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

    // ── Keyboard builders ─────────────────────────────────────────────────────

    /**
     * Returns the inline keyboard JSON for the START / STOP session control.
     */
    public static String sessionKeyboard(boolean sessionRunning) {
        try {
            JSONArray buttons = new JSONArray();
            if (!sessionRunning) {
                JSONObject start = new JSONObject();
                start.put("text",          "▶️ Start Session");
                start.put("callback_data", "cmd_start");
                JSONArray row = new JSONArray();
                row.put(start);
                buttons.put(row);
            } else {
                JSONObject stop = new JSONObject();
                stop.put("text",          "⏹ Stop Session");
                stop.put("callback_data", "cmd_stop");
                JSONObject status = new JSONObject();
                status.put("text",          "📊 Status");
                status.put("callback_data", "cmd_status");
                JSONArray row = new JSONArray();
                row.put(stop);
                row.put(status);
                buttons.put(row);
            }

            JSONObject keyboard = new JSONObject();
            keyboard.put("inline_keyboard", buttons);
            return keyboard.toString();

        } catch (Exception e) {
            return null;
        }
    }

    // ── Success / failure reply builders ─────────────────────────────────────

    /**
     * Mirrors the success reply format from bot-server.js.
     */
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
