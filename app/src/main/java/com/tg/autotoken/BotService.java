package com.tg.autotoken;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class BotService extends Service {

    // ── Intent actions ────────────────────────────────────────────────────────
    public static final String ACTION_START   = "com.tg.autotoken.START";
    public static final String ACTION_STOP    = "com.tg.autotoken.STOP";
    public static final String ACTION_STATUS  = "com.tg.autotoken.STATUS";

    // ── Broadcasts to MainActivity ────────────────────────────────────────────
    public static final String BROADCAST_LOG   = "com.tg.autotoken.LOG";
    public static final String EXTRA_LOG_MSG   = "log_msg";
    public static final String BROADCAST_STATE = "com.tg.autotoken.STATE";
    public static final String EXTRA_RUNNING   = "running";
    public static final String EXTRA_PROCESSED = "processed";

    // ── Notification ──────────────────────────────────────────────────────────
    private static final String CHANNEL_ID = "bot_service_channel";
    private static final int    NOTIF_ID   = 1001;

    // ── Poll interval ─────────────────────────────────────────────────────────
    private static final long POLL_INTERVAL_MS = 200L;

    // ── Awaiting-input state keys ─────────────────────────────────────────────
    private static final String AWAIT_FIREBASE = "firebase";
    private static final String AWAIT_DEVICE   = "device";

    private Config          config;
    private TelegramBot     bot;
    private ExecutorService executor;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private PowerManager.WakeLock wakeLock;

    private long processedCount = 0;
    private final SimpleDateFormat timeFmt =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    /**
     * Per-chat awaiting state: chatId → what we are waiting for ("firebase" / "device").
     * Null / absent means normal operation.
     */
    private final Map<String, String> awaitingInput = new HashMap<>();

    // ─────────────────────────────────────────────────────────────────────────
    @Override
    public void onCreate() {
        super.onCreate();
        config   = new Config(this);
        executor = Executors.newSingleThreadExecutor();

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TgAutoToken:WakeLock");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createNotificationChannel();
        startForeground(NOTIF_ID, buildNotification("Starting…"));

        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            stopSession();
            return START_NOT_STICKY;
        }
        if (ACTION_STATUS.equals(action)) {
            broadcastState();
            return START_STICKY;
        }

        // Default / ACTION_START
        if (!running.get()) {
            startSession();
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        stopSession();
        super.onDestroy();
    }

    // ── Session control ───────────────────────────────────────────────────────

    private void startSession() {
        if (!config.isValid()) {
            log("❌ Config incomplete — set Firebase URL and Device ID via the bot");
            stopSelf();
            return;
        }

        bot = new TelegramBot(config.getBotToken());
        running.set(true);
        config.setSessionRunning(true);
        processedCount = 0;

        if (!wakeLock.isHeld()) wakeLock.acquire();

        updateNotification("🟢 Running — polling Telegram…");
        log("▶️ Session started | Device: " + config.getDeviceId() + " | SIM: " + config.getSim());
        broadcastState();

        executor.submit(() -> {
            String keyboard = TelegramBot.mainKeyboard(config.getSim(), true);
            bot.sendMessage(config.getChannelId(),
                    TelegramBot.buildMenuText(
                            config.getFirebaseUrl(), config.getDeviceId(),
                            config.getSim(), true, processedCount),
                    keyboard);
        });

        executor.submit(this::pollLoop);
    }

    private void stopSession() {
        running.set(false);
        config.setSessionRunning(false);

        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();

        log("⏹ Session stopped");
        updateNotification("⚫ Idle");
        broadcastState();

        if (bot != null) {
            String keyboard = TelegramBot.mainKeyboard(config.getSim(), false);
            bot.sendMessage(config.getChannelId(),
                    "🛑 <b>Session Stopped</b>\n\n"
                  + "📊 Total processed: " + processedCount + "\n"
                  + "🕐 " + timeFmt.format(new Date()),
                    keyboard);
        }

        stopForeground(true);
        stopSelf();
    }

    // ── Polling loop ──────────────────────────────────────────────────────────

    private void pollLoop() {
        log("🔄 Poll loop started (200 ms)");

        while (running.get()) {
            try {
                long offset  = config.getLastUpdateId() + 1;
                JSONArray updates = bot.getUpdates(offset, 0);

                for (int i = 0; i < updates.length(); i++) {
                    if (!running.get()) break;
                    JSONObject update = updates.getJSONObject(i);
                    handleUpdate(update);
                    long newId = update.getLong("update_id");
                    if (newId >= config.getLastUpdateId()) {
                        config.setLastUpdateId(newId);
                    }
                }

                Thread.sleep(POLL_INTERVAL_MS);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log("⚠️ Poll error: " + e.getMessage());
                try { Thread.sleep(2000); } catch (InterruptedException ie) { break; }
            }
        }

        log("🔄 Poll loop ended");
    }

    // ── Update handler ────────────────────────────────────────────────────────

    private void handleUpdate(JSONObject update) throws Exception {

        // ── Callback query (button press) ─────────────────────────────────────
        if (update.has("callback_query")) {
            JSONObject cq   = update.getJSONObject("callback_query");
            String cbId     = cq.getString("id");
            String data     = cq.optString("callback_data", "");
            JSONObject from = cq.has("message")
                    ? cq.getJSONObject("message").getJSONObject("chat")
                    : cq.getJSONObject("from");
            String chatId   = String.valueOf(from.getLong("id"));

            bot.answerCallback(cbId, null);
            handleCallback(chatId, data);
            return;
        }

        // ── Regular message ───────────────────────────────────────────────────
        if (!update.has("message")) return;
        JSONObject msg = update.getJSONObject("message");
        String chatId  = String.valueOf(msg.getJSONObject("chat").getLong("id"));
        String text    = msg.optString("text", "").trim();
        if (text.isEmpty()) return;

        // Commands override everything (including awaiting state)
        if (text.startsWith("/")) {
            awaitingInput.remove(chatId);
            handleCommand(chatId, text);
            return;
        }

        // ── Check if we are waiting for config input from this chat ───────────
        String awaiting = awaitingInput.get(chatId);
        if (awaiting != null) {
            awaitingInput.remove(chatId);
            handleConfigInput(chatId, awaiting, text);
            return;
        }

        // ── Try to parse as SMS/token format ──────────────────────────────────
        SmsParser.ParseResult parsed = SmsParser.parse(text);
        if (parsed == null) return;

        // Guard: Firebase URL and Device ID must be configured before sending
        if (!config.isFullyConfigured()) {
            sendMainMenu(chatId,
                    "⚠️ <b>Not fully configured yet.</b>\n"
                  + "Please set Firebase URL and Device ID using the buttons below.");
            return;
        }

        log("📨 " + parsed.type + " → " + parsed.to);

        long startMs = System.currentTimeMillis();
        boolean ok = FirebaseHelper.sendSmsCommand(
                config.getFirebaseUrl(),
                config.getDeviceId(),
                parsed.to,
                parsed.message,
                config.getSim());
        long elapsed = System.currentTimeMillis() - startMs;
        String time  = timeFmt.format(new Date()) + " (" + elapsed + "ms)";

        if (ok) {
            processedCount++;
            bot.sendMessage(chatId, TelegramBot.buildSuccessReply(
                    parsed.type, parsed.to, config.getSim(),
                    config.getDeviceId(), parsed.message, time));
            log("✅ Sent to Firebase in " + elapsed + "ms");
        } else {
            bot.sendMessage(chatId, TelegramBot.buildErrorReply(
                    parsed.type, parsed.to, "Firebase write failed"));
            log("❌ Firebase write failed for " + parsed.to);
        }

        broadcastState();
    }

    // ── Callback handler ──────────────────────────────────────────────────────

    private void handleCallback(String chatId, String data) {
        switch (data) {

            case "cfg_firebase":
                // Enter waiting state — next plain message from this chat = Firebase URL
                awaitingInput.put(chatId, AWAIT_FIREBASE);
                bot.sendMessage(chatId,
                        "🔗 <b>Set Firebase URL</b>\n\n"
                      + "Send me the Firebase Realtime Database URL.\n"
                      + "Example:\n"
                      + "<code>https://your-project-default-rtdb.firebaseio.com</code>");
                break;

            case "cfg_device":
                // Enter waiting state — next plain message = Device ID
                awaitingInput.put(chatId, AWAIT_DEVICE);
                bot.sendMessage(chatId,
                        "📲 <b>Set Device ID</b>\n\n"
                      + "Send me the Device ID registered in your Firebase.\n"
                      + "Example: <code>device_abc123</code>");
                break;

            case "cfg_sim1":
                config.setSim(1);
                log("📶 SIM set to 1");
                sendMainMenu(chatId, "✅ SIM 1 selected.");
                break;

            case "cfg_sim2":
                config.setSim(2);
                log("📶 SIM set to 2");
                sendMainMenu(chatId, "✅ SIM 2 selected.");
                break;

            case "cmd_start":
                if (running.get()) {
                    sendMainMenu(chatId, "🟢 Session is already running.");
                } else {
                    startSession();
                }
                break;

            case "cmd_stop":
                bot.sendMessage(chatId, "⏹ Stopping session…");
                stopSession();
                break;

            case "cmd_status":
                sendMainMenu(chatId, null);
                break;
        }
    }

    // ── Config input handler (runs after user sends value following a prompt) ─

    private void handleConfigInput(String chatId, String field, String value) {
        switch (field) {
            case AWAIT_FIREBASE:
                // Strip trailing slash / .json if pasted by mistake
                String fbUrl = value.trim();
                if (fbUrl.endsWith(".json")) fbUrl = fbUrl.substring(0, fbUrl.lastIndexOf('/'));
                if (fbUrl.endsWith("/"))     fbUrl = fbUrl.substring(0, fbUrl.length() - 1);
                config.setFirebaseUrl(fbUrl);
                log("🔗 Firebase URL saved");
                sendMainMenu(chatId, "✅ Firebase URL saved:\n<code>" + fbUrl + "</code>");
                break;

            case AWAIT_DEVICE:
                config.setDeviceId(value.trim());
                log("📲 Device ID saved: " + value.trim());
                sendMainMenu(chatId, "✅ Device ID saved: <code>" + value.trim() + "</code>");
                break;
        }
    }

    // ── Command handler ───────────────────────────────────────────────────────

    private void handleCommand(String chatId, String cmd) {
        switch (cmd.toLowerCase().split("\\s+")[0]) {
            case "/start":
            case "/ping":
            case "/menu":
                sendMainMenu(chatId, null);
                break;
            case "/status":
                sendMainMenu(chatId, null);
                break;
            case "/stop":
                bot.sendMessage(chatId, "⏹ Stopping session…");
                stopSession();
                break;
            default:
                break;
        }
    }

    /** Sends the main menu card, optionally prepending a one-line notice. */
    private void sendMainMenu(String chatId, String notice) {
        String menuText = TelegramBot.buildMenuText(
                config.getFirebaseUrl(), config.getDeviceId(),
                config.getSim(), running.get(), processedCount);
        if (notice != null && !notice.isEmpty()) {
            menuText = notice + "\n\n" + menuText;
        }
        String keyboard = TelegramBot.mainKeyboard(config.getSim(), running.get());
        bot.sendMessage(chatId, menuText, keyboard);
    }

    // ── Notifications ─────────────────────────────────────────────────────────

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Bot Service", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Tg AutoToken polling service");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String status) {
        Intent openApp = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, BotService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Tg AutoToken")
                .setContentText(status)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .addAction(android.R.drawable.ic_delete, "Stop", stopPi)
                .setOngoing(true)
                .setSilent(true)
                .build();
    }

    private void updateNotification(String status) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(status));
    }

    // ── Broadcast helpers ─────────────────────────────────────────────────────

    private void log(String msg) {
        String line = "[" + timeFmt.format(new Date()) + "] " + msg;
        Intent i = new Intent(BROADCAST_LOG);
        i.putExtra(EXTRA_LOG_MSG, line);
        sendBroadcast(i);
    }

    private void broadcastState() {
        Intent i = new Intent(BROADCAST_STATE);
        i.putExtra(EXTRA_RUNNING,   running.get());
        i.putExtra(EXTRA_PROCESSED, processedCount);
        sendBroadcast(i);
    }
}
