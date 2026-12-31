package com.warnet.client;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.*;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.Locale;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout root, setup;
    private TextView status, timer;
    private long end;                       // memakai elapsedRealtime, aman dari ubah jam
    private boolean running = true, locked;
    private volatile PrintWriter out;
    private volatile Socket socket;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("billing", MODE_PRIVATE);
        end = SystemClock.elapsedRealtime() + prefs.getLong("sisa", 0) * 1000;

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(48, 48, 48, 48);
        timer = new TextView(this);
        timer.setTextSize(40);
        timer.setGravity(Gravity.CENTER);
        status = new TextView(this);
        status.setGravity(Gravity.CENTER);

        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        EditText name = field("Nama, contoh: HP 01", prefs.getString("nama", ""));
        EditText ip = field("IP server, contoh: 192.168.1.10", prefs.getString("ip", ""));
        Button go = new Button(this);
        go.setText("Sambungkan");
        go.setOnClickListener(v -> {
            String n = name.getText().toString().trim().replace("|", "");
            String a = ip.getText().toString().trim();
            if (n.isEmpty() || a.isEmpty()) return;
            prefs.edit().putString("nama", n).putString("ip", a).apply();
            setup.setVisibility(LinearLayout.GONE);
            connect(n, a);
        });
        setup.addView(name);
        setup.addView(ip);
        setup.addView(go);
        root.addView(timer);
        root.addView(status);
        root.addView(setup);
        setContentView(root);

        String n = prefs.getString("nama", ""), a = prefs.getString("ip", "");
        if (!n.isEmpty() && !a.isEmpty()) {
            setup.setVisibility(LinearLayout.GONE);
            connect(n, a);
        }
        tick.run();
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine();
        e.setHintTextColor(Color.GRAY);
        return e;
    }

    private long remaining() {
        return Math.max(0, (end - SystemClock.elapsedRealtime() + 999) / 1000);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long t = remaining();
            prefs.edit().putLong("sisa", t).apply();
            boolean kosong = t == 0;
            root.setBackgroundColor(kosong ? Color.rgb(17, 24, 39) : Color.WHITE);
            int text = kosong ? Color.WHITE : Color.BLACK;
            timer.setTextColor(text);
            status.setTextColor(text);
            for (int i = 0; i < setup.getChildCount(); i++)
                if (setup.getChildAt(i) instanceof EditText) ((EditText) setup.getChildAt(i)).setTextColor(text);
            timer.setText(kosong ? "Terkunci"
                    : String.format(Locale.US, "%02d:%02d:%02d", t / 3600, t / 60 % 60, t % 60));
            status.setText(kosong ? "Silakan hubungi operator"
                    : t <= 300 ? "Waktu hampir habis!" : "Selamat bermain");
            if (out == null) status.append("\n(belum terhubung ke server)");
            // kunci hanya setelah pernah diisi nama dan IP
            boolean lock = kosong && setup.getVisibility() != LinearLayout.VISIBLE;
            if (lock != locked) {
                locked = lock;
                try { if (lock) startLockTask(); else stopLockTask(); }
                catch (RuntimeException ignored) { }
            }
            ui.postDelayed(this, 1000);
        }
    };

    private void connect(String name, String ip) {
        new Thread(() -> {
            while (running) {
                ScheduledExecutorService beat = Executors.newSingleThreadScheduledExecutor();
                try (Socket s = new Socket()) {
                    socket = s;
                    s.connect(new InetSocketAddress(ip, 5000), 3000);
                    PrintWriter w = new PrintWriter(s.getOutputStream(), true);
                    out = w;
                    beat.scheduleWithFixedDelay(() -> w.println(name + "|" + remaining()), 0, 1, TimeUnit.SECONDS);
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
                    String line;
                    while ((line = in.readLine()) != null) {
                        String cmd = line;
                        ui.post(() -> apply(cmd));
                    }
                } catch (IOException ignored) {
                } finally {
                    out = null;
                    beat.shutdownNow();
                }
                SystemClock.sleep(3000);
            }
        }).start();
    }

    private void apply(String cmd) {
        long now = SystemClock.elapsedRealtime();
        if (cmd.equals("STOP")) end = now;
        else if (cmd.startsWith("ADD ")) end = Math.max(end, now) + Long.parseLong(cmd.substring(4)) * 1000;
    }

    @Override public void onBackPressed() { }

    @Override protected void onDestroy() {
        super.onDestroy();
        running = false;
        ui.removeCallbacks(tick);
        sender.execute(() -> {
            try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        });
        sender.shutdown();
    }
}
