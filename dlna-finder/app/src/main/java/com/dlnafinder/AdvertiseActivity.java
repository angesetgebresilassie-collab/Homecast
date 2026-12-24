package com.dlnafinder;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;

/** Announces the phone as a DLNA media server and shows who talks to it. */
public class AdvertiseActivity extends Activity {
    private static final String UDN = "uuid:6f1c2a90-4b7d-4e2a-9c31-d1a0f1nder01";
    private static final String TYPE = "urn:schemas-upnp-org:device:MediaServer:1";
    private static final String SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1";
    private static final int PORT = 8200;

    private TextView out;
    private volatile boolean alive = true;
    private MulticastSocket ssdp;
    private ServerSocket http;
    private final Set<String> seen = Collections.synchronizedSet(new HashSet<String>());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);
        Button scanner = new Button(this);
        scanner.setText("Open scanner");
        scanner.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)));
        out = new TextView(this);
        out.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.addView(out);
        root.addView(scanner);
        root.addView(sv);
        setContentView(root);
        log("Advertising as \"Phone Videos\". Keep this screen open.");
        new Thread(this::runSsdp).start();
        new Thread(this::runHttp).start();
    }

    @Override
    protected void onDestroy() {
        alive = false;
        if (ssdp != null) ssdp.close();
        try {
            if (http != null) http.close();
        } catch (IOException ignored) { }
        super.onDestroy();
    }

    private void log(String s) {
        runOnUiThread(() -> out.append(s + "\n"));
    }

    private List<Object[]> connections() throws SocketException {
        List<Object[]> list = new ArrayList<>();
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!n.isUp() || n.isLoopback()) continue;
            for (InetAddress a : Collections.list(n.getInetAddresses())) {
                if (a instanceof Inet4Address) list.add(new Object[]{n, a});
            }
        }
        return list;
    }

    private String[][] targets() {
        return new String[][]{
                {"upnp:rootdevice", UDN + "::upnp:rootdevice"},
                {UDN, UDN},
                {TYPE, UDN + "::" + TYPE},
                {SERVICE, UDN + "::" + SERVICE}};
    }

    private void send(String text, InetAddress to, int port) throws IOException {
        byte[] d = text.getBytes("UTF-8");
        ssdp.send(new DatagramPacket(d, d.length, to, port));
    }

    private String location(InetAddress local) {
        return "LOCATION: http://" + local.getHostAddress() + ":" + PORT + "/desc.xml\r\n"
                + "CACHE-CONTROL: max-age=1800\r\nSERVER: Android UPnP/1.0 DlnaFinder/1.0\r\n";
    }

    private void announce(InetAddress group) {
        try {
            for (Object[] c : connections()) {
                ssdp.setNetworkInterface((NetworkInterface) c[0]);
                for (String[] t : targets()) {
                    send("NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nNTS: ssdp:alive\r\nNT: "
                            + t[0] + "\r\nUSN: " + t[1] + "\r\n" + location((InetAddress) c[1]) + "\r\n",
                            group, 1900);
                }
            }
        } catch (IOException e) {
            if (alive) log("Announce failed: " + e.getMessage());
        }
    }

    private void runSsdp() {
        try {
            InetAddress group = InetAddress.getByName("239.255.255.250");
            ssdp = new MulticastSocket(1900);
            for (Object[] c : connections()) {
                NetworkInterface n = (NetworkInterface) c[0];
                log("Connection " + n.getName() + ": " + ((InetAddress) c[1]).getHostAddress());
                try {
                    ssdp.joinGroup(new InetSocketAddress(group, 1900), n);
                } catch (IOException e) {
                    log(n.getName() + ": cannot listen: " + e.getMessage());
                }
            }
            ssdp.setSoTimeout(1000);
            long next = 0;
            byte[] buf = new byte[4096];
            while (alive) {
                if (System.currentTimeMillis() > next) {
                    announce(group);
                    next = System.currentTimeMillis() + 5000;
                }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    ssdp.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                answer(p);
            }
        } catch (IOException e) {
            if (alive) log("Discovery stopped: " + e.getMessage());
        }
    }

    private void answer(DatagramPacket p) throws IOException {
        byte[] from = p.getAddress().getAddress();
        InetAddress local = null;
        for (Object[] c : connections()) {
            InetAddress a = (InetAddress) c[1];
            if (a.equals(p.getAddress())) return; // our own packet
            byte[] mine = a.getAddress();
            if (from.length == 4 && mine[0] == from[0] && mine[1] == from[1] && mine[2] == from[2]) local = a;
        }
        String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
        String first = r.split("\r\n", 2)[0];
        String host = p.getAddress().getHostAddress();
        if (seen.add(host + " " + first)) log("HEARD " + host + ": " + first);
        if (local == null || !first.startsWith("M-SEARCH")) return;
        for (String[] t : targets()) {
            if (r.contains("ssdp:all") || r.contains(t[0])) {
                send("HTTP/1.1 200 OK\r\nEXT:\r\nST: " + t[0] + "\r\nUSN: " + t[1] + "\r\n"
                        + location(local) + "\r\n", p.getAddress(), p.getPort());
            }
        }
    }

    private void runHttp() {
        String xml = "<?xml version=\"1.0\"?><root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion><device>"
                + "<deviceType>" + TYPE + "</deviceType><friendlyName>Phone Videos</friendlyName>"
                + "<manufacturer>DlnaFinder</manufacturer><modelName>DlnaFinder</modelName>"
                + "<UDN>" + UDN + "</UDN><serviceList><service><serviceType>" + SERVICE + "</serviceType>"
                + "<serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>"
                + "<SCPDURL>/cd.xml</SCPDURL><controlURL>/control</controlURL><eventSubURL>/event</eventSubURL>"
                + "</service></serviceList></device></root>";
        try {
            http = new ServerSocket(PORT);
            while (alive) {
                try (Socket s = http.accept()) {
                    s.setSoTimeout(3000);
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                    String line = in.readLine();
                    if (line == null) continue;
                    log("REQUEST from " + s.getInetAddress().getHostAddress() + ": " + line);
                    String status = line.contains("/desc.xml") ? "200 OK" : "404 Not Found";
                    String body = line.contains("/desc.xml") ? xml : "";
                    s.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Type: text/xml\r\n"
                            + "Content-Length: " + body.getBytes("UTF-8").length
                            + "\r\nConnection: close\r\n\r\n" + body).getBytes("UTF-8"));
                } catch (IOException e) {
                    if (alive) log("Request failed: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            if (alive) log("Server stopped: " + e.getMessage());
        }
    }
}
