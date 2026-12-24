package com.codm.optimizer;
import android.app.Activity;
import android.os.Bundle;
import android.os.IBinder;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.audiofx.Equalizer;
import android.view.View;
import android.widget.*;
import rikka.shizuku.Shizuku;
import java.util.regex.*;

public class MainActivity extends Activity {
    private LinearLayout layout;
    private TextView status, log;
    private IShellService service;
    private Equalizer eq;
    private int width, height;
    private boolean bound;
    private final int REQUEST = 41;
    private Shizuku.UserServiceArgs args;
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, IBinder b) {
            service = IShellService.Stub.asInterface(b); bound = true; refresh();
        }
        public void onServiceDisconnected(ComponentName n) { service = null; bound = false; refresh(); }
    };
    private final Shizuku.OnBinderReceivedListener received = () -> refresh();
    private final Shizuku.OnBinderDeadListener dead = () -> { service = null; bound = false; refresh(); };
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code == REQUEST) { if (result == PackageManager.PERMISSION_GRANTED) connect(); else say("Permission denied"); }
    };
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        args = new Shizuku.UserServiceArgs(new ComponentName(this, ShellService.class))
                .daemon(false).processNameSuffix("display").version(1);
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(0xff10131c);
        layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL); layout.setPadding(32,40,32,40); scroll.addView(layout); setContentView(scroll);
        text("CODM OPTIMIZER", 28); text("Display & audio tools", 16);
        status = text("Checking Shizuku…", 16);
        button("Connect Shizuku", v -> connect());
        text("STRETCHED RESOLUTION", 20);
        text("Changes the whole device display. Save your work first. Some games may ignore it.", 14);
        button("Read current size", v -> readSize());
        button("Stretch 90% width", v -> stretch(90));
        button("Stretch 80% width", v -> stretch(80));
        button("Stretch 70% width", v -> stretch(70));
        button("Restore original size", v -> restore());
        text("FOOTSTEP AUDIO", 20);
        text("System audio effect, if supported by your device. Keep volume comfortable.", 14);
        button("Enable footstep EQ", v -> audio(true));
        button("Disable EQ", v -> audio(false));
        log = text("Ready.", 14);
        Shizuku.addBinderReceivedListenerSticky(received); Shizuku.addBinderDeadListener(dead); Shizuku.addRequestPermissionResultListener(permission); refresh();
    }
    private TextView text(String s, int size) { TextView t = new TextView(this); t.setText(s); t.setTextColor(Color.WHITE); t.setTextSize(size); t.setPadding(0,16,0,12); layout.addView(t); return t; }
    private void button(String s, View.OnClickListener l) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setOnClickListener(l); layout.addView(b); }
    private void say(String s) { if (log != null) log.setText(s); }
    private void refresh() {
        runOnUiThread(() -> { if (status != null) status.setText(!Shizuku.pingBinder() ? "Shizuku: not running" : service != null ? "Shizuku: connected" : "Shizuku: running — connect"); });
    }
    private void connect() {
        try {
            if (!Shizuku.pingBinder()) { say("Start Shizuku first, then connect."); return; }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) { Shizuku.requestPermission(REQUEST); return; }
            if (service == null) Shizuku.bindUserService(args, connection);
            else readSize();
        } catch (Exception e) { say("Connection error: " + e.getMessage()); }
    }
    private void readSize() {
        if (service == null) { say("Connect Shizuku first."); return; }
        try {
            String s = service.getSize(); say(s);
            Matcher m = Pattern.compile("Physical size:\\s*(\\d+)x(\\d+)").matcher(s);
            if (m.find()) { width = Integer.parseInt(m.group(1)); height = Integer.parseInt(m.group(2)); }
        } catch (Exception e) { say(e.toString()); }
    }
    private void stretch(int percent) {
        if (service == null) { say("Connect Shizuku first."); return; }
        if (width == 0) readSize();
        if (width == 0) { say("Could not read physical size."); return; }
        try { say(service.setSize(Math.round(width * percent / 100f), height)); } catch (Exception e) { say(e.toString()); }
    }
    private void restore() { if (service == null) { say("Connect Shizuku first."); return; } try { say(service.resetSize()); } catch (Exception e) { say(e.toString()); } }
    private void audio(boolean enable) {
        try {
            if (!enable) { if (eq != null) { eq.setEnabled(false); eq.release(); eq = null; } say("EQ disabled."); return; }
            if (eq == null) eq = new Equalizer(0, 0);
            short[] range = eq.getBandLevelRange();
            for (short i = 0; i < eq.getNumberOfBands(); i++) {
                int hz = eq.getCenterFreq(i) / 1000;
                int gain = hz < 250 ? -300 : hz < 1000 ? -100 : hz < 6000 ? 350 : 150;
                eq.setBandLevel(i, (short)Math.max(range[0], Math.min(range[1], gain)));
            }
            eq.setEnabled(true); say("EQ enabled. Check if it affects game audio; support varies.");
        } catch (Exception e) { if (eq != null) { eq.release(); eq = null; } say("EQ unavailable: " + e.getMessage()); }
    }
    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received); Shizuku.removeBinderDeadListener(dead); Shizuku.removeRequestPermissionResultListener(permission);
        if (bound) { try { Shizuku.unbindUserService(args, connection, true); } catch (Exception ignored) {} }
        if (eq != null) { eq.release(); eq = null; } super.onDestroy();
    }
}