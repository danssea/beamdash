package com.sol.beamdash;

/**
 * Один кадр телеметрии. Создаётся заново на каждый пакет,
 * поэтому читать его можно без блокировок (ссылка volatile).
 */
public class Telemetry {

    public long timeMs;          // время пакета от игры, мс
    public int flags;            // биты: 0x2000 = показывать буст, 0x4000 = км/ч, 0x8000 = бар
    public int gear;             // сырое значение (0=R, 1=N, 2=первая...)
    public float speedMs;        // м/с
    public float rpm;
    public float turbo;          // бар
    public float engineTemp;     // °C  (в панели это WATER)
    public float fuel;           // 0..1
    public float oilPressure;    // бар
    public float oilTemp;        // °C
    public int dashLights;       // битовая маска лампочек
    public float throttle;
    public float brake;
    public float clutch;

    public long receivedAt;      // System.currentTimeMillis() при получении

    /** Скорость в км/ч. */
    public float kmh() {
        return speedMs * 3.6f;
    }

    /** Топливо в процентах. */
    public float fuelPercent() {
        return fuel * 100f;
    }

    /** Подпись передачи: R, N, 1..9. */
    public String gearLabel() {
        int g = gear;
        // Вариант 1: ASCII ('R','N','1'..'9') — так делает классический OutGauge
        if (g >= 48 && g <= 90) {
            char c = (char) g;
            if (c == 'R' || c == 'N') return String.valueOf(c);
            if (c >= '1' && c <= '9') return String.valueOf(c);
            return "-";
        }
        // Вариант 2: индекс (0=R, 1=N, 2=первая) — так делает BeamNG
        if (g == 0) return "R";
        if (g == 1) return "N";
        if (g >= 2 && g <= 10) return String.valueOf(g - 1);
        return "-";
    }

    /** true = метрическая система (км/ч). */
    public boolean metric() {
        return (flags & 0x4000) != 0 || flags == 0;
    }

    /** true = буст в барах, иначе PSI. */
    public boolean turboInBar() {
        return (flags & 0x8000) != 0 || flags == 0;
    }
}
