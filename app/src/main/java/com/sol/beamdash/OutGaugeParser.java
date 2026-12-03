package com.sol.beamdash;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Разбор пакета OutGauge от BeamNG.drive.
 *
 * Структура (little-endian, C repr(C)):
 *   0   uint32  time
 *   4   char[4] car
 *   8   uint16  flags
 *   10  uint8   gear
 *   11  uint8   playerId
 *   12  float   speed      (м/с)
 *   16  float   rpm
 *   20  float   turbo      (бар)
 *   24  float   engineTemp (°C)
 *   28  float   fuel       (0..1)
 *   32  float   oilPressure(бар)
 *   36  float   oilTemp    (°C)
 *   40  uint32  availableLights
 *   44  uint32  dashLights
 *   48  float   throttle
 *   52  float   brake
 *   56  float   clutch
 *   60  char[16] display1
 *   76  char[16] display2
 *   92  int32   id
 *   всего 96 байт
 */
public class OutGaugeParser {

    public static final int FULL_SIZE = 96;
    public static final int MIN_SIZE = 40;   // столько нужно для основных приборов

    public static Telemetry parse(byte[] buf, int len) {
        if (buf == null || len < MIN_SIZE) return null;

        ByteBuffer b = ByteBuffer.wrap(buf, 0, len).order(ByteOrder.LITTLE_ENDIAN);

        Telemetry t = new Telemetry();
        t.timeMs     = b.getInt(0) & 0xFFFFFFFFL;
        t.flags      = b.getShort(8) & 0xFFFF;
        t.gear       = buf[10] & 0xFF;
        t.speedMs    = b.getFloat(12);
        t.rpm        = b.getFloat(16);
        t.turbo      = b.getFloat(20);
        t.engineTemp = b.getFloat(24);
        t.fuel       = b.getFloat(28);
        if (len >= 40) t.oilPressure = b.getFloat(32);
        if (len >= 40) t.oilTemp     = b.getFloat(36);
        if (len >= 48) t.dashLights  = b.getInt(44);
        if (len >= 60) {
            t.throttle = b.getFloat(48);
            t.brake    = b.getFloat(52);
            t.clutch   = b.getFloat(56);
        }
        t.receivedAt = System.currentTimeMillis();

        if (Float.isNaN(t.rpm) || Float.isInfinite(t.rpm)) t.rpm = 0f;
        if (Float.isNaN(t.speedMs) || Float.isInfinite(t.speedMs)) t.speedMs = 0f;

        return t;
    }
}
