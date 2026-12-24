package com.dlnafinder;

import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

public class MainActivity extends Activity {
    private TextView out;
    private Button scan;
    private int running;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);
        scan = new Button(this);
        scan.setText("Scan all connections");
        scan.setOnClickListener(v -> start());
        out = new TextView(this);
        out.setTextIsSelectable(true);
        out.setText("Turn on USB tethering, turn off any VPN, then scan.");
        ScrollView sv = new ScrollView(this);
        sv.addView(out);
        root.addView(scan);
        root.addView(sv);
        setContentView(root);
    }

    private void log(String s) {
        runOnUiThread(() -> out.append(s + "\n"));
    }

    private void start() {
        out.setText("");
        List<Object[]> targets = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) {
                    if (!(a.getAddress() instanceof Inet4Address)) continue;
                    log("Connection " + n.getName() + ": " + a.getAddress().getHostAddress()
                            + "/" + a.getNetworkPrefixLength());
                    targets.add(new Object[]{n, a.getAddress()});
                }
            }
        } catch (Exception e) {
            log("Could not list connections: " + e);
        }
        if (targets.isEmpty()) {
            log("No IPv4 connections found.");
            return;
        }
        log("Scanning...\n");
        scan.setEnabled(false);
        running = targets.size();
        for (Object[] t : targets) {
            new Thread(() -> {
                search((NetworkInterface) t[0], (InetAddress) t[1]);
                runOnUiThread(() -> {
                    if (--running == 0) {
                        scan.setEnabled(true);
                        out.append("Done.\n");
                    }
                });
            }).start();
        }
    }

    private void search(NetworkInterface n, InetAddress local) {
        String name = n.getName();
        Set<String> seen = new HashSet<>();
        try (MulticastSocket s = new MulticastSocket(new InetSocketAddress(local, 0))) {
            byte[] msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n").getBytes("UTF-8");
            try {
                s.setNetworkInterface(n);
                for (int i = 0; i < 3; i++)
                    s.send(new DatagramPacket(msg, msg.length, InetAddress.getByName("239.255.255.250"), 1900));
            } catch (IOException e) {
                log(name + ": multicast failed: " + e.getMessage());
            }
            // Also ask every address in the local /24 directly, in case multicast is blocked
            byte[] ip = local.getAddress();
            int self = ip[3] & 255;
            for (int h = 1; h < 255; h++) {
                if (h == self) continue;
                ip[3] = (byte) h;
                try {
                    s.send(new DatagramPacket(msg, msg.length, InetAddress.getByAddress(ip), 1900));
                } catch (IOException ignored) { }
            }
            s.setSoTimeout(1000);
            long end = System.currentTimeMillis() + 8000;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
                Matcher m = Pattern.compile("(?im)^location:\\s*(\\S+)").matcher(r);
                if (m.find() && seen.add(m.group(1)))
                    describe(name, p.getAddress().getHostAddress(), m.group(1));
            }
        } catch (Exception e) {
            log(name + ": " + e);
        }
        if (seen.isEmpty()) log(name + ": no devices answered.\n");
    }

    private void describe(String iface, String host, String location) {
        String info = "FOUND on " + iface + " at " + host + "\n" + location;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(location).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            StringBuilder x = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = in.readLine()) != null && x.length() < 100000) x.append(line);
            }
            Matcher m = Pattern.compile("<friendlyName>(.*?)</friendlyName>").matcher(x);
            if (m.find()) info += "\nName: " + m.group(1);
            info += x.indexOf("MediaRenderer") >= 0 ? "\nCAN RECEIVE CASTS (MediaRenderer)" : "\nNot a cast receiver";
        } catch (Exception e) {
            info += "\nCould not read details: " + e.getMessage();
        }
        log(info + "\n");
    }
}
