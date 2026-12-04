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
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputEditText;

public class MainActivity extends AppCompatActivity {

    private Config config;

    // ── UI views ──────────────────────────────────────────────────────────────
    private TextInputEditText etBotToken, etChannelId, etFirebaseUrl, etDeviceId;
    private RadioGroup        rgSim;
    private Button            btnStart, btnStop, btnClearLog;
    private TextView          tvStatus, tvLog, tvSessionDevice, tvSessionSim,
                               tvSessionSpeed, tvSessionProcessed;
    private LinearLayout      llSessionInfo;
    private ScrollView        svLog;

    // ── State ─────────────────────────────────────────────────────────────────
    private boolean sessionRunning = false;
    private final StringBuilder logBuffer = new StringBuilder();

    // ── BroadcastReceiver ─────────────────────────────────────────────────────
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            switch (intent.getAction() == null ? "" : intent.getAction()) {

                case BotService.BROADCAST_LOG:
                    String msg = intent.getStringExtra(BotService.EXTRA_LOG_MSG);
                    if (msg != null) appendLog(msg);
                    break;

                case BotService.BROADCAST_STATE:
                    boolean running   = intent.getBooleanExtra(BotService.EXTRA_RUNNING, false);
                    long    processed = intent.getLongExtra(BotService.EXTRA_PROCESSED, 0);
                    updateSessionState(running, processed);
                    break;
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
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter();
        filter.addAction(BotService.BROADCAST_LOG);
        filter.addAction(BotService.BROADCAST_STATE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }

        // Sync state with running service
        boolean wasRunning = config.isSessionRunning();
        updateSessionState(wasRunning, 0);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(receiver); } catch (Exception ignored) { }
    }

    // ── View binding ──────────────────────────────────────────────────────────

    private void bindViews() {
        etBotToken     = findViewById(R.id.et_bot_token);
        etChannelId    = findViewById(R.id.et_channel_id);
        etFirebaseUrl  = findViewById(R.id.et_firebase_url);
        etDeviceId     = findViewById(R.id.et_device_id);
        rgSim          = findViewById(R.id.rg_sim);
        btnStart       = findViewById(R.id.btn_start);
        btnStop        = findViewById(R.id.btn_stop);
        btnClearLog    = findViewById(R.id.btn_clear_log);
        tvStatus       = findViewById(R.id.tv_status);
        tvLog          = findViewById(R.id.tv_log);
        svLog          = findViewById(R.id.sv_log);
        llSessionInfo  = findViewById(R.id.ll_session_info);
        tvSessionDevice    = findViewById(R.id.tv_session_device);
        tvSessionSim       = findViewById(R.id.tv_session_sim);
        tvSessionSpeed     = findViewById(R.id.tv_session_speed);
        tvSessionProcessed = findViewById(R.id.tv_session_processed);

        tvLog.setMovementMethod(new ScrollingMovementMethod());
    }

    // ── Restore saved config ──────────────────────────────────────────────────

    private void restoreFields() {
        setText(etBotToken,    config.getBotToken());
        setText(etChannelId,   config.getChannelId());
        setText(etFirebaseUrl, config.getFirebaseUrl());
        setText(etDeviceId,    config.getDeviceId());

        int sim = config.getSim();
        if (sim == 2) rgSim.check(R.id.rb_sim2);
        else          rgSim.check(R.id.rb_sim1);
    }

    private void setText(TextInputEditText v, String s) {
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
        if (!saveFields()) return;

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

    /** Validates and persists fields. Returns false if validation fails. */
    private boolean saveFields() {
        String token     = getText(etBotToken);
        String channelId = getText(etChannelId);
        String firebase  = getText(etFirebaseUrl);
        String deviceId  = getText(etDeviceId);
        int    sim       = (rgSim.getCheckedRadioButtonId() == R.id.rb_sim2) ? 2 : 1;

        if (token.isEmpty())     { toast("Bot Token is required");     return false; }
        if (channelId.isEmpty()) { toast("Channel ID is required");    return false; }
        if (firebase.isEmpty())  { toast("Firebase URL is required");  return false; }
        if (deviceId.isEmpty())  { toast("Device ID is required");     return false; }

        config.setBotToken(token);
        config.setChannelId(channelId);
        config.setFirebaseUrl(firebase);
        config.setDeviceId(deviceId);
        config.setSim(sim);

        return true;
    }

    private String getText(TextInputEditText v) {
        CharSequence cs = v.getText();
        return cs == null ? "" : cs.toString().trim();
    }

    // ── State updates ─────────────────────────────────────────────────────────

    private void updateSessionState(boolean running, long processed) {
        sessionRunning = running;

        if (running) {
            tvStatus.setText("🟢  Session Running");
            tvStatus.setTextColor(getColor(R.color.accent_green));
            btnStart.setEnabled(false);
            btnStop.setEnabled(true);

            llSessionInfo.setVisibility(View.VISIBLE);
            tvSessionDevice.setText("📲 Device: " + config.getDeviceId());
            tvSessionSim.setText("📶 SIM: " + config.getSim());
            tvSessionSpeed.setText("⚡ Poll: 200ms");
            tvSessionProcessed.setText("✅ Processed: " + processed);

        } else {
            tvStatus.setText("⚫  Idle");
            tvStatus.setTextColor(getColor(R.color.text_secondary));
            btnStart.setEnabled(true);
            btnStop.setEnabled(false);
            llSessionInfo.setVisibility(View.GONE);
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

        // Auto-scroll to bottom
        svLog.post(() -> svLog.fullScroll(View.FOCUS_DOWN));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
