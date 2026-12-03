package com.sol.beamdash;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Поиск relay в локальной сети.
 *
 * Шлём broadcast "BEAMDASH?" на порт 4446, relay отвечает "BEAMDASH!".
 * Из ответа берём IP компьютера. Так не надо вручную вписывать адрес,
 * и всё продолжает работать, когда роутер выдаёт компьютеру новый IP.
 */
public class Discovery {

    public static final int PORT = 4446;

    private static final byte[] ASK = {'B', 'E', 'A', 'M', 'D', 'A', 'S', 'H', '?'};
    private static final byte[] PREFIX = {'B', 'E', 'A', 'M', 'D', 'A', 'S', 'H', '!'};

    private static final int WAIT_MS = 2000;

    /** Возвращает IP компьютера с relay или null, если никто не ответил. */
    public static String find() {
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setBroadcast(true);

            List<String> targets = broadcastAddresses();
            byte[] buf = new byte[64];
            long deadline = System.currentTimeMillis() + WAIT_MS;

            while (System.currentTimeMillis() < deadline) {
                for (String t : targets) {
                    try {
                        DatagramPacket out = new DatagramPacket(
                                ASK, ASK.length, InetAddress.getByName(t), PORT);
                        sock.send(out);
                    } catch (Exception ignored) {
                    }
                }

                // короткое ожидание ответа после каждой пачки
                sock.setSoTimeout(250);
                try {
                    DatagramPacket in = new DatagramPacket(buf, buf.length);
                    sock.receive(in);
                    if (matches(buf, in.getLength())) {
                        return in.getAddress().getHostAddress();
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (sock != null) {
                try { sock.close(); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    /** Первый не-loopback IPv4 этого телефона — то, что надо вписать в игре для UDP. */
    public static String localIpv4() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName();
                if (name == null || !name.startsWith("wlan")) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (a != null && a.getAddress().length == 4) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean matches(byte[] buf, int len) {
        if (len < PREFIX.length) return false;
        for (int i = 0; i < PREFIX.length; i++) {
            if (buf[i] != PREFIX[i]) return false;
        }
        return true;
    }

    /** Общий broadcast плюс широковещательный адрес каждой реальной подсети. */
    private static List<String> broadcastAddresses() {
        List<String> out = new ArrayList<String>();
        out.add("255.255.255.255");
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null) {
                        String s = b.getHostAddress();
                        if (!out.contains(s)) out.add(s);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
