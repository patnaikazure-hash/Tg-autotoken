package com.tg.autotoken;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputEditText;

public class MainActivity extends AppCompatActivity {

    private Config config;

    // ── UI views ──────────────────────────────────────────────────────────────
    private TextInputEditText etBotToken;
    private Button            btnStart, btnStop, btnClearLog;
    private TextView          tvStatus, tvLog, tvHint;
    private ScrollView        svLog;

    // ── State ─────────────────────────────────────────────────────────────────
    private final StringBuilder logBuffer = new StringBuilder();

    // ── BroadcastReceiver ─────────────────────────────────────────────────────
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (action == null) return;

            if (action.equals(BotService.BROADCAST_LOG)) {
                String msg = intent.getStringExtra(BotService.EXTRA_LOG_MSG);
                if (msg != null) appendLog(msg);

            } else if (action.equals(BotService.BROADCAST_LOG_HISTORY)) {
                String history = intent.getStringExtra(BotService.EXTRA_LOG_HISTORY);
                if (history != null && !history.isEmpty()) {
                    logBuffer.setLength(0);
                    appendLog(history.trim());
                }

            } else if (action.equals(BotService.BROADCAST_STATE)) {
                boolean running   = intent.getBooleanExtra(BotService.EXTRA_RUNNING, false);
                long    processed = intent.getLongExtra(BotService.EXTRA_PROCESSED, 0);
                updateSessionState(running, processed);
            }
        }
    };

    // ─────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        config = new Config(this);
        bindViews();
        restoreFields();
        setupListeners();

        // Register receiver in onCreate so we never miss broadcasts
        IntentFilter filter = new IntentFilter();
        filter.addAction(BotService.BROADCAST_LOG);
        filter.addAction(BotService.BROADCAST_LOG_HISTORY);
        filter.addAction(BotService.BROADCAST_STATE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Replay buffered log lines in case service was running before app opened
        BotService.replayLog(this);
        updateSessionState(config.isSessionRunning(), 0);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(receiver); } catch (Exception ignored) { }
    }

    // ── View binding ──────────────────────────────────────────────────────────

    private void bindViews() {
        etBotToken  = findViewById(R.id.et_bot_token);
        btnStart    = findViewById(R.id.btn_start);
        btnStop     = findViewById(R.id.btn_stop);
        btnClearLog = findViewById(R.id.btn_clear_log);
        tvStatus    = findViewById(R.id.tv_status);
        tvLog       = findViewById(R.id.tv_log);
        tvHint      = findViewById(R.id.tv_hint);
        svLog       = findViewById(R.id.sv_log);

        tvLog.setMovementMethod(new ScrollingMovementMethod());
    }

    // ── Restore saved config ──────────────────────────────────────────────────

    private void restoreFields() {
        setFieldText(etBotToken, config.getBotToken());
    }

    private void setFieldText(TextInputEditText v, String s) {
        if (s != null && !s.isEmpty()) v.setText(s);
    }

    // ── Listeners ─────────────────────────────────────────────────────────────

    private void setupListeners() {
        btnStart.setOnClickListener(v -> startSession());
        btnStop.setOnClickListener(v  -> stopSession());
        btnClearLog.setOnClickListener(v -> {
            logBuffer.setLength(0);
            tvLog.setText("");
        });
    }

    // ── Start / stop ──────────────────────────────────────────────────────────

    private void startSession() {
        String token = getFieldText(etBotToken);

        if (token.isEmpty()) { toast("Bot Token is required"); return; }

        config.setBotToken(token);

        Intent serviceIntent = new Intent(this, BotService.class);
        serviceIntent.setAction(BotService.ACTION_START);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void stopSession() {
        Intent serviceIntent = new Intent(this, BotService.class);
        serviceIntent.setAction(BotService.ACTION_STOP);
        startService(serviceIntent);
    }

    private String getFieldText(TextInputEditText v) {
        CharSequence cs = v.getText();
        return cs == null ? "" : cs.toString().trim();
    }

    // ── State updates ─────────────────────────────────────────────────────────

    private void updateSessionState(boolean running, long processed) {
        if (running) {
            tvStatus.setText("🟢  Session Running");
            tvStatus.setTextColor(getColor(R.color.accent_green));
            btnStart.setEnabled(false);
            btnStop.setEnabled(true);
            tvHint.setVisibility(View.VISIBLE);
            tvHint.setText("✅ " + processed + " processed  •  Send /start in Telegram to manage");
        } else {
            tvStatus.setText("⚫  Idle");
            tvStatus.setTextColor(getColor(R.color.text_secondary));
            btnStart.setEnabled(true);
            btnStop.setEnabled(false);
            tvHint.setVisibility(View.VISIBLE);
            tvHint.setText("💡 Set Firebase & Device ID via the Telegram bot after starting");
        }
    }

    // ── Log ───────────────────────────────────────────────────────────────────

    private void appendLog(String msg) {
        logBuffer.append(msg).append("\n");

        // Keep last 200 lines
        String[] lines = logBuffer.toString().split("\n");
        if (lines.length > 200) {
            logBuffer.setLength(0);
            int start = lines.length - 200;
            for (int i = start; i < lines.length; i++) {
                logBuffer.append(lines[i]).append("\n");
            }
        }

        tvLog.setText(logBuffer.toString());
        svLog.post(() -> svLog.fullScroll(View.FOCUS_DOWN));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
