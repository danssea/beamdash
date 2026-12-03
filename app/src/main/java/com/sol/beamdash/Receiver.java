package com.sol.beamdash;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Приём телеметрии. Два режима:
 *
 *  UDP — слушаем порт напрямую. BeamNG шлёт пакеты прямо на телефон.
 *        Работает только по Wi-Fi, зато не нужно никаких программ на компьютере.
 *
 *  TCP — подключаемся к relay на компьютере. Работает и по Wi-Fi, и по кабелю
 *        (по кабелю — через "adb reverse tcp:4445 tcp:4445").
 */
public class Receiver implements Runnable {

    public static final int MODE_UDP = 0;
    public static final int MODE_TCP = 1;

    public interface Listener {
        void onTelemetry(Telemetry t);
        void onStatus(String text, boolean ok);
    }

    private final int mode;
    private final String host;
    private final int port;
    private final Listener listener;

    private volatile boolean running = true;
    private DatagramSocket udpSocket;

    public Receiver(int mode, String host, int port, Listener listener) {
        this.mode = mode;
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    public void stop() {
        running = false;
        DatagramSocket s = udpSocket;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void run() {
        if (mode == MODE_UDP) runUdp();
        else runTcp();
    }

    // ------------------------------------------------------------------ UDP

    private void runUdp() {
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.bind(new InetSocketAddress(port));
            sock.setSoTimeout(2000);
            udpSocket = sock;

            status("UDP :" + port + " — слушаю", true);

            byte[] buf = new byte[2048];
            while (running) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(p);
                } catch (SocketTimeoutException te) {
                    continue;               // просто ждём дальше
                }
                Telemetry t = OutGaugeParser.parse(p.getData(), p.getLength());
                if (t != null) listener.onTelemetry(t);
            }
        } catch (Exception e) {
            status("UDP не поднялся: " + shortErr(e), false);
        } finally {
            if (sock != null) {
                try { sock.close(); } catch (Exception ignored) {}
            }
        }
    }

    // ------------------------------------------------------------------ TCP

    private void runTcp() {
        while (running) {
            Socket s = null;
            try {
                status("ищу relay...", false);

                s = openRelay();
                if (s == null) {
                    status("relay не найден — пробую снова", false);
                    sleep(1500);
                    continue;
                }

                s.setTcpNoDelay(true);
                s.setSoTimeout(5000);

                DataInputStream in = new DataInputStream(
                        new BufferedInputStream(s.getInputStream(), 4096));

                byte[] hdr = new byte[2];
                byte[] buf = new byte[2048];

                while (running) {
                    // Заголовок кадра. Если в эфире тишина (игра на паузе или в меню) —
                    // НЕ рвём соединение, просто ждём дальше. Иначе телефон будет
                    // переподключаться по десять раз в минуту.
                    if (!readExact(in, hdr, 2)) continue;

                    int n = ((hdr[0] & 0xFF) << 8) | (hdr[1] & 0xFF);
                    if (n <= 0 || n > buf.length) {
                        throw new IOException("битый кадр " + n);
                    }
                    if (!readExact(in, buf, n)) {
                        throw new IOException("обрыв на середине кадра");
                    }

                    Telemetry t = OutGaugeParser.parse(buf, n);
                    if (t != null) listener.onTelemetry(t);
                }
            } catch (Exception e) {
                if (!running) return;
                status("TCP: " + shortErr(e) + " — пробую снова", false);
                sleep(1200);
            } finally {
                if (s != null) {
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
        }
    }

    /**
     * Ищет relay по очереди: явный адрес -> localhost (кабель через adb reverse)
     * -> поиск в сети по broadcast. Возвращает уже открытое соединение.
     */
    private Socket openRelay() {
        if (host != null && !host.isEmpty() && !"auto".equalsIgnoreCase(host)) {
            Socket s = tryConnect(host);
            if (s != null) return s;
        }

        Socket s = tryConnect("127.0.0.1");
        if (s != null) return s;

        // быстрые варианты не сработали — ищем в локальной сети
        if (running) {
            status("ищу relay в сети...", false);
            String found = Discovery.find();
            if (found != null) {
                s = tryConnect(found);
                if (s != null) return s;
            }
        }
        return null;
    }

    private Socket tryConnect(String h) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(h, port), 1200);
            status("TCP " + h + ":" + port + " — есть связь", true);
            return s;
        } catch (Exception e) {
            try { s.close(); } catch (Exception ignored) {}
            return null;
        }
    }

    /**
     * Читает ровно len байт.
     *
     * Важно различать два случая:
     *   - таймаут, а прочитано НОЛЬ байт — это простой, ждём дальше спокойно;
     *   - таймаут ПОСРЕДИ кадра — это сломанный поток (обрезанный кадр), и ждать
     *     бессмысленно: так можно зависнуть навсегда и панель замрёт.
     * Поэтому считаем застои и после трёх подряд сдаёмся — соединение
     * переподнимется, и поток синхронизируется заново.
     */
    private boolean readExact(DataInputStream in, byte[] dst, int len) throws IOException {
        int got = 0;
        int stalls = 0;

        while (got < len) {
            try {
                int r = in.read(dst, got, len - got);
                if (r < 0) throw new IOException("соединение закрыто");
                got += r;
                stalls = 0;
            } catch (SocketTimeoutException te) {
                if (!running) return false;
                if (got == 0) return false;          // кадр ещё не начался — это простой
                if (++stalls >= 3) {
                    throw new IOException("поток потерян на " + got + " из " + len + " байт");
                }
            }
        }
        return true;
    }


    // --------------------------------------------------------------- утилиты

    private void status(String text, boolean ok) {
        if (running) listener.onStatus(text, ok);
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }

    private static String shortErr(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        return m;
    }
}
