package com.tg.autotoken;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class BotService extends Service {

    // ── Intent actions ────────────────────────────────────────────────────────
    public static final String ACTION_START   = "com.tg.autotoken.START";
    public static final String ACTION_STOP    = "com.tg.autotoken.STOP";
    public static final String ACTION_STATUS  = "com.tg.autotoken.STATUS";

    // ── Broadcast back to MainActivity ────────────────────────────────────────
    public static final String BROADCAST_LOG  = "com.tg.autotoken.LOG";
    public static final String EXTRA_LOG_MSG  = "log_msg";
    public static final String BROADCAST_STATE = "com.tg.autotoken.STATE";
    public static final String EXTRA_RUNNING  = "running";
    public static final String EXTRA_PROCESSED = "processed";

    // ── Notification ──────────────────────────────────────────────────────────
    private static final String CHANNEL_ID   = "bot_service_channel";
    private static final int    NOTIF_ID     = 1001;

    // ── Poll interval ─────────────────────────────────────────────────────────
    private static final long POLL_INTERVAL_MS = 200L;

    private Config          config;
    private TelegramBot     bot;
    private ExecutorService executor;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private PowerManager.WakeLock wakeLock;

    private long processedCount = 0;
    private final SimpleDateFormat timeFmt =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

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
            log("❌ Config incomplete — fill all fields");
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

        // Send startup message to Telegram
        executor.submit(() -> {
            String keyboard = TelegramBot.sessionKeyboard(true);
            bot.sendMessage(config.getChannelId(),
                    "🤖 <b>Tg AutoToken Bot Started</b>\n\n"
                  + "📲 Device: <code>" + config.getDeviceId() + "</code>\n"
                  + "📶 SIM: " + config.getSim() + "\n"
                  + "🕐 " + timeFmt.format(new Date()),
                    keyboard);
        });

        executor.submit(this::pollLoop);
    }

    private void stopSession() {
        running.set(false);
        config.setSessionRunning(false);

        if (wakeLock.isHeld()) wakeLock.release();

        log("⏹ Session stopped");
        updateNotification("⚫ Idle");
        broadcastState();

        // Notify Telegram
        if (bot != null) {
            String keyboard = TelegramBot.sessionKeyboard(false);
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
        log("🔄 Poll loop started (interval: 200ms)");

        while (running.get()) {
            try {
                long offset = config.getLastUpdateId() + 1;
                JSONArray updates = bot.getUpdates(offset, 0); // short-poll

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

        // ── Callback query (inline keyboard button press) ─────────────────────
        if (update.has("callback_query")) {
            JSONObject cq   = update.getJSONObject("callback_query");
            String cbId     = cq.getString("id");
            String data     = cq.optString("callback_data", "");
            String chatId   = cq.getJSONObject("from").optString("id", config.getChannelId());

            bot.answerCallback(cbId, null);

            switch (data) {
                case "cmd_start":
                    // already running — tell them so
                    bot.sendMessage(chatId, "✅ Session is already running.",
                            TelegramBot.sessionKeyboard(true));
                    break;
                case "cmd_stop":
                    bot.sendMessage(chatId, "⏹ Stopping session…");
                    stopSession();
                    break;
                case "cmd_status":
                    sendStatusMessage(chatId);
                    break;
            }
            return;
        }

        // ── Regular message ───────────────────────────────────────────────────
        if (!update.has("message")) return;
        JSONObject msg   = update.getJSONObject("message");
        String chatId    = String.valueOf(msg.getJSONObject("chat").getLong("id"));
        String text      = msg.optString("text", "").trim();

        if (text.isEmpty()) return;

        // Commands
        if (text.startsWith("/")) {
            handleCommand(chatId, text);
            return;
        }

        // Try to parse as an SMS/token format
        SmsParser.ParseResult parsed = SmsParser.parse(text);
        if (parsed == null) return; // not a recognised format, ignore silently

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
            String reply = TelegramBot.buildSuccessReply(
                    parsed.type, parsed.to, config.getSim(),
                    config.getDeviceId(), parsed.message, time);
            bot.sendMessage(chatId, reply);
            log("✅ Sent to Firebase in " + elapsed + "ms");
        } else {
            String reply = TelegramBot.buildErrorReply(
                    parsed.type, parsed.to, "Firebase write failed");
            bot.sendMessage(chatId, reply);
            log("❌ Firebase write failed for " + parsed.to);
        }

        broadcastState();
    }

    // ── Command handler ───────────────────────────────────────────────────────

    private void handleCommand(String chatId, String cmd) {
        switch (cmd.toLowerCase().split("\\s+")[0]) {
            case "/start":
            case "/ping":
                bot.sendMessage(chatId,
                        "🤖 <b>Tg AutoToken</b> is live!\n\n"
                      + "📲 Device: <code>" + config.getDeviceId() + "</code>\n"
                      + "📶 SIM: " + config.getSim() + "\n"
                      + "✅ Processed: " + processedCount,
                        TelegramBot.sessionKeyboard(true));
                break;
            case "/status":
                sendStatusMessage(chatId);
                break;
            case "/stop":
                bot.sendMessage(chatId, "⏹ Stopping session…");
                stopSession();
                break;
            default:
                // ignore unknown commands
                break;
        }
    }

    private void sendStatusMessage(String chatId) {
        bot.sendMessage(chatId,
                "📊 <b>Session Status</b>\n\n"
              + "🟢 Running\n"
              + "📲 Device: <code>" + config.getDeviceId() + "</code>\n"
              + "📶 SIM: " + config.getSim() + "\n"
              + "✅ Processed: " + processedCount + "\n"
              + "🕐 " + timeFmt.format(new Date()),
                TelegramBot.sessionKeyboard(true));
    }

    // ── Notifications ─────────────────────────────────────────────────────────

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "Bot Service",
                    NotificationManager.IMPORTANCE_LOW);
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
