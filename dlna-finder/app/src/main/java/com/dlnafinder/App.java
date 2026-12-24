package com.dlnafinder;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.net.*;
import java.util.*;

/** Adds a "Share log" button to every screen and keeps each screen's text. */
public class App extends Application implements Application.ActivityLifecycleCallbacks {
    private final Map<String, String> logs = new LinkedHashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
    }

    private TextView find(View v) {
        if (v instanceof TextView && !(v instanceof Button)) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = find(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private void save(Activity a) {
        TextView t = find(a.findViewById(android.R.id.content));
        if (t != null) logs.put(a.getClass().getSimpleName(), t.getText().toString());
    }

    private String report() {
        StringBuilder s = new StringBuilder("Phone: " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + "\n\nAll connections:\n");
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                s.append(n.getName()).append(n.isUp() ? " up" : " down");
                for (InetAddress a : Collections.list(n.getInetAddresses())) s.append(" ").append(a.getHostAddress());
                s.append("\n");
            }
        } catch (SocketException e) {
            s.append("Could not list: ").append(e.getMessage()).append("\n");
        }
        for (Map.Entry<String, String> e : logs.entrySet()) {
            s.append("\n== ").append(e.getKey()).append(" ==\n").append(e.getValue());
        }
        return s.toString();
    }

    @Override
    public void onActivityResumed(Activity a) {
        ViewGroup content = a.findViewById(android.R.id.content);
        View root = content.getChildAt(0);
        if (!(root instanceof LinearLayout) || root.getTag() != null) return;
        root.setTag("log");
        Button b = new Button(a);
        b.setText("Share log");
        b.setOnClickListener(v -> {
            save(a);
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, report());
            a.startActivity(Intent.createChooser(send, "Share log"));
        });
        ((LinearLayout) root).addView(b, 0);
    }

    @Override public void onActivityPaused(Activity a) { save(a); }
    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
