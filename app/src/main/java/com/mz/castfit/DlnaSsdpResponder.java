package com.mz.castfit;

import android.os.Build;
import android.util.Log;

import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Extra SSDP responder that answers discovery searches immediately instead of waiting
 * for jUPnP's spec-mandated random delay. It covers:
 *
 *   urn:schemas-dlna-org:device:1-0           (many Chinese cast apps search this)
 *   urn:schemas-upnp-org:device:MediaRenderer:1
 *   upnp:rootdevice
 *   AVTransport / RenderingControl / ConnectionManager
 *   ssdp:all
 *
 * All responses point at jUPnP's device description, so the phone still gets the full
 * service list. Duplicate responses with jUPnP are harmless (controllers de-dupe by USN).
 */
final class DlnaSsdpResponder implements Runnable {

    private static final String TAG = "CastFitDlna";

    private static final String GROUP = "239.255.255.250";
    private static final int PORT = 1900;
    private static final String DLNA_DEVICE = "urn:schemas-dlna-org:device:1-0";
    private static final String RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1";
    private static final String ROOT = "upnp:rootdevice";
    private static final String AVT = "urn:schemas-upnp-org:service:AVTransport:1";
    private static final String RCS = "urn:schemas-upnp-org:service:RenderingControl:1";
    private static final String CM = "urn:schemas-upnp-org:service:ConnectionManager:1";
    private static final String SERVER = "Linux/5.15 UPnP/1.0 jUPnP/3.0 DLNADOC/1.50";

    private final String localIp;
    private final String location;
    private final String dlnaUsn;
    private final String rendererUsn;
    private final String rootUsn;
    private final String avtUsn;
    private final String rcsUsn;
    private final String cmUsn;
    private final int bootId = (int) ((System.currentTimeMillis() / 1000L) & 0x7fffffff);

    private volatile boolean running = true;
    private volatile MulticastSocket socket;

    volatile boolean joined;
    volatile int searches;
    volatile int replies;
    volatile String failure;
    String ip() { return localIp; }

    boolean isRunning() { return running; }
    private Thread thread;
    private Thread notifier;

    DlnaSsdpResponder(String udn, String localIp, String location) {
        this.localIp = localIp;
        this.location = location;
        this.dlnaUsn = udn + "::" + DLNA_DEVICE;
        this.rendererUsn = udn + "::" + RENDERER;
        this.rootUsn = udn + "::" + ROOT;
        this.avtUsn = udn + "::" + AVT;
        this.rcsUsn = udn + "::" + RCS;
        this.cmUsn = udn + "::" + CM;
    }

    void start() {
        thread = new Thread(this, "DlnaSsdpResponder");
        thread.start();
        notifier = new Thread(this::notifyLoop, "DlnaSsdpNotifier");
        notifier.start();
    }

    void stop() {
        running = false;
        try {
            sendNotify("ssdp:byebye");
        } catch (Throwable ignored) {
        }
        if (socket != null) {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
        if (thread != null) thread.interrupt();
        if (notifier != null) notifier.interrupt();
    }

    @Override
    public void run() {
        try {
            socket = new MulticastSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(PORT));
            socket.setTimeToLive(4);
            socket.setSoTimeout(1000);

            InetAddress group = InetAddress.getByName(GROUP);
            NetworkInterface nif = NetworkInterface.getByInetAddress(InetAddress.getByName(localIp));
            if (nif != null) socket.setNetworkInterface(nif);
            if (Build.VERSION.SDK_INT >= 24 && nif != null) {
                socket.joinGroup(new InetSocketAddress(group, PORT), nif);
            } else {
                socket.joinGroup(group);
            }

            joined = true;
            byte[] buf = new byte[4096];
            while (running) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    continue;
                } catch (Throwable t) {
                    if (!running) break;
                    throw t;
                }

                String request = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                if (!request.regionMatches(true, 0, "M-SEARCH", 0, 8)) {
                    continue;
                }
                if (localIp.equals(packet.getAddress().getHostAddress())) continue;
                searches++;
                String st = header(request, "ST");
                if (st == null) continue;
                st = st.trim();

                try {
                    if (st.equalsIgnoreCase(RENDERER)) {
                        respond(packet, RENDERER, rendererUsn);
                    } else if (st.equalsIgnoreCase(DLNA_DEVICE)) {
                        respond(packet, DLNA_DEVICE, dlnaUsn);
                    } else if (st.equalsIgnoreCase(ROOT)) {
                        respond(packet, ROOT, rootUsn);
                    } else if (st.equalsIgnoreCase(AVT)) {
                        respond(packet, AVT, avtUsn);
                    } else if (st.equalsIgnoreCase(RCS)) {
                        respond(packet, RCS, rcsUsn);
                    } else if (st.equalsIgnoreCase(CM)) {
                        respond(packet, CM, cmUsn);
                    } else if (st.equalsIgnoreCase("ssdp:all")) {
                        respond(packet, RENDERER, rendererUsn);
                        respond(packet, DLNA_DEVICE, dlnaUsn);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "send response failed", t);
                }
            }
        } catch (Throwable t) {
            if (running) {
                failure = t.getClass().getSimpleName();
                Log.w(TAG, "SSDP responder stopped", t);
            }
        } finally {
            running = false;
            if (socket != null) socket.close();
            if (notifier != null) notifier.interrupt();
        }
    }

    private void respond(DatagramPacket request, String st, String usn) throws Exception {
        byte[] response = buildResponse(st, usn).getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(response, response.length,
                request.getAddress(), request.getPort()));
        replies++;
    }

    private void notifyLoop() {
        try {
            Thread.sleep(300);
            if (!running) return;
            sendNotify("ssdp:alive");
            while (running) {
                Thread.sleep(120_000L);
                if (!running) break;
                sendNotify("ssdp:alive");
            }
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            Log.w(TAG, "notify loop failed", t);
        }
    }

    private void sendNotify(String nts) {
        sendNotify(nts, DLNA_DEVICE, dlnaUsn);
        sendNotify(nts, RENDERER, rendererUsn);
        sendNotify(nts, ROOT, rootUsn);
    }

    private void sendNotify(String nts, String nt, String usn) {
        if (socket == null || socket.isClosed()) return;
        String msg = "NOTIFY * HTTP/1.1\r\n"
                + "HOST: " + GROUP + ":" + PORT + "\r\n"
                + "CACHE-CONTROL: max-age=1800\r\n"
                + "LOCATION: " + location + "\r\n"
                + "NT: " + nt + "\r\n"
                + "NTS: " + nts + "\r\n"
                + "SERVER: " + SERVER + "\r\n"
                + "USN: " + usn + "\r\n"
                + "BOOTID.UPNP.ORG: " + bootId + "\r\n"
                + "CONFIGID.UPNP.ORG: 1\r\n"
                + "\r\n";
        try {
            byte[] data = msg.getBytes(StandardCharsets.UTF_8);
            socket.send(new DatagramPacket(data, data.length,
                    InetAddress.getByName(GROUP), PORT));
        } catch (Throwable t) {
            Log.w(TAG, "send notify failed", t);
        }
    }

    private String buildResponse(String st, String usn) {
        return "HTTP/1.1 200 OK\r\n"
                + "CACHE-CONTROL: max-age=1800\r\n"
                + "DATE: " + date() + "\r\n"
                + "EXT:\r\n"
                + "LOCATION: " + location + "\r\n"
                + "SERVER: " + SERVER + "\r\n"
                + "ST: " + st + "\r\n"
                + "USN: " + usn + "\r\n"
                + "BOOTID.UPNP.ORG: " + bootId + "\r\n"
                + "CONFIGID.UPNP.ORG: 1\r\n"
                + "\r\n";
    }

    private static String header(String request, String name) {
        for (String line : request.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) {
                return line.substring(colon + 1).trim();
            }
        }
        return null;
    }

    private static String date() {
        SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("GMT"));
        return format.format(new Date());
    }
}
