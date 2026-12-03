package com.sol.beamdash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Рисует панель приборов на Canvas. Никаких внешних библиотек.
 */
public class DashView extends View {

    // ------------------------------------------------------------- настройки
    /** Обороты, при которых полоса заполнена целиком. Меняется в настройках. */
    private float redline = 7000f;
    /** Имперские единицы: мили/ч, °F, psi. */
    private boolean imperial = false;
    /** Обороты, с которых начинаем мигать. 0 = брать красную зону. */
    private float shiftRpm = 0f;
    /** Интервал мигания, миллисекунды. */
    private int flashMs = 120;

    private static final int SEGS = 44;        // сегментов в полосе оборотов
    private static final int SHIFT_LIGHTS = 8; // лампочки переключения

    // ---------------------------------------------------------------- цвета
    // Внимание: цвета приложения менять только по прямой просьбе. Пометки
    // на скриншотах пользователь рисует, чтобы показать «что есть что»,
    // и их цвета не означают «сделай так же». Фон — исключение: он его
    // отдельно попросил чистым чёрным.
    //
    // B_* — базовые цвета. C_* — рабочие на текущий кадр: либо базовые,
    // либо инвертированные, когда мигает индикатор переключения.
    private static final int B_BG     = 0xFF000000;
    private static final int B_PANEL  = 0xFF000000;
    private static final int B_BOX    = 0xFF161B23;
    private static final int B_LINE   = 0xFF232A35;
    private static final int B_DIM    = 0xFF1B212B;
    private static final int B_TX     = 0xFFE9EDF3;
    private static final int B_TX2    = 0xFF8A93A3;
    private static final int B_TX3    = 0xFF5A6272;
    private static final int B_GREEN  = 0xFF4FC48A;
    private static final int B_AMBER  = 0xFFE5A94A;
    private static final int B_RED    = 0xFFE2574A;
    private static final int B_BLUE   = 0xFF5B9CF8;

    private int C_BG, C_PANEL, C_BOX, C_LINE, C_DIM;
    private int C_TX, C_TX2, C_TX3, C_GREEN, C_AMBER, C_RED, C_BLUE;

    /** Инверсия — это XOR по каналам RGB; прозрачность сохраняем. */
    private static int flip(int color) {
        return color ^ 0x00FFFFFF;
    }

    private void applyPalette(boolean invert) {
        C_BG    = invert ? flip(B_BG)    : B_BG;
        C_PANEL = invert ? flip(B_PANEL) : B_PANEL;
        C_BOX   = invert ? flip(B_BOX)   : B_BOX;
        C_LINE  = invert ? flip(B_LINE)  : B_LINE;
        C_DIM   = invert ? flip(B_DIM)   : B_DIM;
        C_TX    = invert ? flip(B_TX)    : B_TX;
        C_TX2   = invert ? flip(B_TX2)   : B_TX2;
        C_TX3   = invert ? flip(B_TX3)   : B_TX3;
        C_GREEN = invert ? flip(B_GREEN) : B_GREEN;
        C_AMBER = invert ? flip(B_AMBER) : B_AMBER;
        C_RED   = invert ? flip(B_RED)   : B_RED;
        C_BLUE  = invert ? flip(B_BLUE)  : B_BLUE;
    }

    // ------------------------------------------------------------- состояние
    private volatile Telemetry tel;
    private volatile String statusText = "запуск...";
    private volatile boolean statusOk = false;
    /** true = режим UDP: подсказки другие, потому что настройка нужна в игре. */
    private volatile boolean udpMode = false;
    /** IP телефона — его надо вписать в игре для режима UDP. */
    private volatile String localIp = null;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private final Typeface tfMono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
    private final Typeface tfSans = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface tfSansB = Typeface.create("sans-serif", Typeface.BOLD);

    public DashView(Context ctx) {
        super(ctx);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.5f);
        applyPalette(false);
    }

    public void setTelemetry(Telemetry t) {
        this.tel = t;
        postInvalidateOnAnimation();
    }

    public void setStatus(String s, boolean ok) {
        this.statusText = s;
        this.statusOk = ok;
        postInvalidateOnAnimation();
    }

    /** Настройки приборов: красная зона и система единиц. */
    public void setUnits(float redline, boolean imperial) {
        this.redline = redline >= 500f ? redline : 7000f;
        this.imperial = imperial;
        postInvalidateOnAnimation();
    }

    public void setUdpMode(boolean udp) {
        this.udpMode = udp;
        postInvalidateOnAnimation();
    }

    public void setLocalIp(String ip) {
        this.localIp = ip;
        postInvalidateOnAnimation();
    }

    /** Индикатор переключения: с каких оборотов мигать и как часто. */
    public void setShift(float shiftRpm, int flashMs) {
        this.shiftRpm = shiftRpm > 0f ? shiftRpm : 0f;
        this.flashMs = Math.max(50, Math.min(2000, flashMs));
        postInvalidateOnAnimation();
    }

    private float toTemp(float celsius) {
        return imperial ? celsius * 9f / 5f + 32f : celsius;
    }

    // ------------------------------------------------------------------ draw

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = w * 0.020f;

        Telemetry t = tel;
        boolean fresh = t != null && (System.currentTimeMillis() - t.receivedAt) < 1500;
        if (!fresh) t = null;   // нет данных — рисуем пустую панель

        float rpm    = t == null ? 0f : t.rpm;
        float spd    = t == null ? 0f : (imperial ? t.speedMs * 2.23694f : t.kmh());
        float boost  = t == null ? 0f : (imperial ? t.turbo * 14.5038f : t.turbo);
        float fuel   = t == null ? 0f : t.fuelPercent();
        float water  = t == null ? 0f : toTemp(t.engineTemp);
        float oil    = t == null ? 0f : toTemp(t.oilTemp);
        String gear  = t == null ? "-" : t.gearLabel();

        // ---- индикатор переключения: экран мигает инверсией цветов.
        // Порог: своя настройка, а если она 0 — берём красную зону.
        float shiftAt = shiftRpm > 0f ? shiftRpm : redline;
        boolean shifting = rpm > 0f && rpm >= shiftAt;
        boolean invert = shifting
                && ((System.currentTimeMillis() / (long) flashMs) % 2L == 0L);
        applyPalette(invert);

        final String spdUnit   = imperial ? "mph" : "km/h";
        final String boostUnit = imperial ? "psi" : "bar";

        int a = fresh ? 255 : 70;   // прозрачность, когда связи нет

        float frac = clamp(rpm / redline, 0f, 1.08f);

        // ---- вертикальная раскладка
        float slH   = h * 0.052f;
        float barH  = h * 0.105f;
        float slTop = pad;
        float barTop = slTop + slH + h * 0.010f;
        float barBot = barTop + barH;

        float botH  = h * 0.135f;
        float botTop = h - pad - botH;

        float midTop = barBot + h * 0.040f;
        float midBot = botTop - h * 0.015f;

        // ---- фон: заливаем весь экран, чтобы при инверсии не осталось чёрных углов
        fill.setColor(C_BG);
        c.drawRect(0f, 0f, w, h, fill);

        // ---- фон панели
        fill.setColor(C_PANEL);
        r.set(pad * 0.4f, pad * 0.4f, w - pad * 0.4f, h - pad * 0.4f);
        c.drawRoundRect(r, h * 0.02f, h * 0.02f, fill);

        // ---- лампочки переключения
        drawShiftLights(c, w, slTop, slH, frac, a);

        // ---- подпись RPM справа сверху
        drawText(c, "RPM " + Math.round(rpm), w - pad * 1.6f, slTop + slH * 0.5f,
                slH * 0.62f, withAlpha(C_TX2, a), Paint.Align.RIGHT, tfMono);

        // ---- полоса оборотов
        drawRpmBar(c, pad * 1.6f, barTop, w - pad * 3.2f, barH, frac, a);

        // ---- слева вертикальная шкала буста
        float boostFull = imperial ? 29f : 2f;
        drawBoostColumn(c, w * 0.055f, midTop, w * 0.036f, midBot - midTop, boost, boostFull, a);

        // ---- передача и скорость
        float leftCx = w * 0.30f;
        float midH = midBot - midTop;
        float gearCy  = midTop + midH * 0.18f;
        float speedCy = midTop + midH * 0.62f;

        drawText(c, gear, leftCx, gearCy, midH * 0.32f, withAlpha(C_TX, a),
                Paint.Align.CENTER, tfMono);

        drawText(c, String.valueOf(Math.round(spd)), leftCx, speedCy, midH * 0.62f,
                withAlpha(C_TX, a), Paint.Align.CENTER, tfMono);
        drawText(c, spdUnit, leftCx, midTop + midH * 0.91f, midH * 0.13f,
                withAlpha(C_TX3, a), Paint.Align.CENTER, tfSans);

        // ---- справа: топливо / вода / масло (уже, как просил)
        float rx0 = w * 0.703f;
        float rx1 = w - pad * 1.6f;
        float rowH = midH / 3f;
        drawReadout(c, rx0, midTop,             rx1, rowH, "FUEL",  fmt0(fuel),  C_GREEN, a);
        drawReadout(c, rx0, midTop + rowH,      rx1, rowH, "WATER", fmt0(water), C_AMBER, a);
        drawReadout(c, rx0, midTop + rowH * 2f, rx1, rowH, "OIL",   fmt0(oil),   C_AMBER, a);

        // ---- низ: буст и статус
        drawBoost(c, w * 0.055f, botTop, botH, boost, boostUnit, a);
        drawStatus(c, w, h, pad, botTop, botH);

        // ---- подсказка, если связи нет
        if (!fresh) {
            String hint = udpMode
                    ? "UDP: в игре укажи IP телефона, а не 127.0.0.1"
                    : "нет данных — нажми, чтобы настроить";
            drawText(c, hint, w * 0.5f, h - pad * 1.2f,
                    h * 0.028f, C_TX3, Paint.Align.CENTER, tfSans);
        }
    }

    // ------------------------------------------------------------ элементы

    private void drawShiftLights(Canvas c, float w, float top, float hgt, float frac, int a) {
        float litF = clamp((frac - 0.80f) / 0.20f, 0f, 1f) * SHIFT_LIGHTS;
        float d = hgt * 0.78f;
        float gap = hgt * 0.40f;
        float totalW = SHIFT_LIGHTS * d + (SHIFT_LIGHTS - 1) * gap;
        float x = w * 0.5f - totalW / 2f;
        float cy = top + hgt * 0.5f;

        for (int i = 0; i < SHIFT_LIGHTS; i++) {
            boolean on = litF >= i + 1;
            boolean partial = !on && litF > i;
            int col = i < 5 ? C_GREEN : (i < 7 ? C_AMBER : C_RED);

            if (on) {
                fill.setColor(withAlpha(col, a));
            } else if (partial) {
                fill.setColor(withAlpha(col, (int) (a * 0.45f)));
            } else {
                fill.setColor(withAlpha(C_DIM, a));
            }
            c.drawCircle(x + i * (d + gap) + d / 2f, cy, d / 2f, fill);
        }
    }

    private void drawRpmBar(Canvas c, float x0, float y0, float width, float hgt,
                            float frac, int a) {
        float gap = hgt * 0.16f;
        float segW = (width - gap * (SEGS - 1)) / SEGS;
        if (segW <= 0) return;

        float litF = frac * SEGS;

        for (int i = 0; i < SEGS; i++) {
            float p = (float) i / (SEGS - 1);
            int col = p < 0.62f ? C_GREEN : (p < 0.86f ? C_AMBER : C_RED);

            boolean on = litF >= i + 1;
            float sx = x0 + i * (segW + gap);

            if (on) {
                fill.setColor(withAlpha(col, a));
            } else {
                fill.setColor(withAlpha(C_DIM, a));
            }
            r.set(sx, y0, sx + segW, y0 + hgt);
            c.drawRoundRect(r, segW * 0.35f, segW * 0.35f, fill);
        }
    }

    /** Вертикальная шкала буста слева: заполняется снизу вверх. */
    private void drawBoostColumn(Canvas c, float x0, float y0, float wdt, float hgt,
                                 float boost, float full, int a) {
        float rad = wdt * 0.42f;

        fill.setColor(withAlpha(C_DIM, a));
        r.set(x0, y0, x0 + wdt, y0 + hgt);
        c.drawRoundRect(r, rad, rad, fill);

        float f = clamp(boost / full, 0f, 1f);
        float fh = hgt * f;
        if (fh > 2f) {
            fill.setColor(withAlpha(C_BLUE, a));
            r.set(x0, y0 + hgt - fh, x0 + wdt, y0 + hgt);
            c.drawRoundRect(r, rad, rad, fill);
        }
    }

    private void drawReadout(Canvas c, float x0, float y0, float x1, float hgt,
                             String label, String value, int accent, int a) {
        float in = hgt * 0.10f;

        fill.setColor(withAlpha(C_BOX, a));
        r.set(x0, y0 + in, x1, y0 + hgt - in);
        c.drawRoundRect(r, hgt * 0.16f, hgt * 0.16f, fill);

        stroke.setColor(withAlpha(C_LINE, a));
        c.drawRoundRect(r, hgt * 0.16f, hgt * 0.16f, stroke);

        float cy = y0 + hgt / 2f;
        float vs = hgt * 0.42f;

        drawText(c, label, x0 + hgt * 0.30f, cy, hgt * 0.20f,
                withAlpha(C_TX2, a), Paint.Align.LEFT, tfSans);
        drawText(c, value, x1 - hgt * 0.30f, cy, vs,
                withAlpha(accent, a), Paint.Align.RIGHT, tfMono);
    }

    /** Подпись и значение буста — стоят прямо под вертикальной шкалой. */
    private void drawBoost(Canvas c, float x0, float y0, float hgt,
                           float boost, String unit, int a) {
        drawText(c, "BOOST", x0, y0 + hgt * 0.28f, hgt * 0.22f, withAlpha(C_TX2, a),
                Paint.Align.LEFT, tfSans);

        String v = String.format("%.1f", boost);
        text.setTypeface(tfMono);
        text.setTextSize(hgt * 0.36f);
        float vw = text.measureText(v);

        float cy = y0 + hgt * 0.68f;
        drawText(c, v, x0, cy, hgt * 0.36f, withAlpha(C_BLUE, a), Paint.Align.LEFT, tfMono);
        drawText(c, unit, x0 + vw + hgt * 0.10f, cy + hgt * 0.06f, hgt * 0.19f,
                withAlpha(C_TX3, a), Paint.Align.LEFT, tfSans);
    }

    private void drawStatus(Canvas c, float w, float h, float pad, float botTop, float botH) {
        boolean ok = statusOk;
        int col = ok ? C_GREEN : C_AMBER;

        float cy = botTop + botH * 0.36f;
        float dot = botH * 0.11f;

        c.drawCircle(w - pad * 1.6f - dot, cy, dot, colorPaint(withAlpha(col, 255)));
        drawText(c, statusText, w - pad * 1.6f - dot * 3.2f, cy, botH * 0.185f,
                withAlpha(C_TX2, 255), Paint.Align.RIGHT, tfSans);

        String hint;
        if (udpMode) {
            hint = localIp != null
                    ? "в игре впиши IP телефона: " + localIp
                    : "в игре впиши IP телефона, а не 127.0.0.1";
        } else {
            hint = "нажми на экран — настройки";
        }
        drawText(c, hint, w - pad * 1.6f, cy + botH * 0.42f,
                botH * 0.155f, withAlpha(C_TX3, 255), Paint.Align.RIGHT, tfSans);
    }

    // ------------------------------------------------------------- утилиты

    private void drawText(Canvas c, String s, float x, float cy, float size,
                          int color, Paint.Align align, Typeface tf) {
        text.setTypeface(tf);
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        Paint.FontMetrics fm = text.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        c.drawText(s, x, baseline, text);
    }

    private final Paint tmp = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Paint colorPaint(int color) {
        tmp.setColor(color);
        return tmp;
    }

    private static int withAlpha(int color, int alpha) {
        if (alpha < 0) alpha = 0;
        if (alpha > 255) alpha = 255;
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static String fmt0(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v)) v = 0f;
        return String.valueOf(Math.round(v));
    }
}
