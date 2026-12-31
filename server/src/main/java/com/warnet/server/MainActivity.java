package com.warnet.server;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final int PORT = 5000;

    private static class Client {
        String name = "?";
        long remaining;
        PrintWriter out;
        Socket socket;
    }

    private final List<Client> clients = new ArrayList<>();   // hanya diakses di UI thread
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private ArrayAdapter<String> adapter;
    private TextView info;
    private ServerSocket server;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 64, 32, 32);
        info = new TextView(this);
        info.setTextSize(18);
        info.setText("IP server: " + localIp() + "  (port " + PORT + ")");
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> menu(clients.get(pos)));
        root.addView(info);
        root.addView(list);
        setContentView(root);
        new Thread(this::listen).start();
    }

    private void listen() {
        try {
            server = new ServerSocket(PORT);
            while (!server.isClosed()) {
                Socket s = server.accept();
                new Thread(() -> handle(s)).start();
            }
        } catch (IOException e) {
            if (!isDestroyed()) runOnUiThread(() -> info.setText("Server gagal: " + e.getMessage()));
        }
    }

    private void handle(Socket s) {
        Client c = new Client();
        try {
            s.setSoTimeout(10000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
            c.out = new PrintWriter(s.getOutputStream(), true);
            c.socket = s;
            String line;
            while ((line = in.readLine()) != null) {
                String[] part = line.split("\\|");
                if (part.length != 2) continue;
                long sisa = Long.parseLong(part[1]);
                runOnUiThread(() -> {
                    c.name = part[0];
                    c.remaining = sisa;
                    if (!clients.contains(c)) {
                        // buang koneksi lama dari client yang sama
                        clients.removeIf(old -> old.name.equals(c.name));
                        clients.add(c);
                    }
                    refresh();
                });
            }
        } catch (IOException | NumberFormatException ignored) {
        } finally {
            try { s.close(); } catch (IOException ignored) { }
            runOnUiThread(() -> { clients.remove(c); refresh(); });
        }
    }

    private void refresh() {
        adapter.clear();
        for (Client c : clients) {
            long t = c.remaining;
            adapter.add(c.name + "   " + (t == 0 ? "Kosong"
                    : String.format(Locale.US, "%02d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)));
        }
    }

    private void menu(Client c) {
        String[] items = {"+ 1 menit (tes)", "+ 30 menit", "+ 1 jam", "+ 2 jam", "Hentikan"};
        String[] commands = {"ADD 60", "ADD 1800", "ADD 3600", "ADD 7200", "STOP"};
        new AlertDialog.Builder(this).setTitle(c.name)
                .setItems(items, (d, i) -> sender.execute(() -> c.out.println(commands[i])))
                .show();
    }

    private String localIp() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (SocketException ignored) { }
        return "tidak ada WiFi";
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        for (Client c : clients) sender.execute(() -> {
            try { c.socket.close(); } catch (IOException ignored) { }
        });
        sender.shutdown();
    }
}
