package com.sol.beamdash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity implements Receiver.Listener {

    private static final String P_MODE = "mode";
    private static final String P_HOST = "host";
    private static final String P_PORT = "port";
    private static final String P_REDLINE = "redline";
    private static final String P_IMPERIAL = "imperial";
    private static final String P_SHIFT_RPM = "shiftRpm";
    private static final String P_FLASH_MS = "flashMs";

    private DashView dash;
    private SharedPreferences prefs;

    private Receiver receiver;
    private Thread rxThread;

    private int mode;
    private String host;
    private int port;
    private float redline;
    private boolean imperial;
    private float shiftRpm;
    private int flashMs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = getSharedPreferences("beamdash", MODE_PRIVATE);
        mode = prefs.getInt(P_MODE, Receiver.MODE_TCP);
        host = prefs.getString(P_HOST, "auto");
        port = prefs.getInt(P_PORT, 4445);
        redline = prefs.getFloat(P_REDLINE, 7000f);
        imperial = prefs.getBoolean(P_IMPERIAL, false);
        shiftRpm = prefs.getFloat(P_SHIFT_RPM, 0f);
        flashMs = prefs.getInt(P_FLASH_MS, 120);

        dash = new DashView(this);
        dash.setUnits(redline, imperial);
        dash.setShift(shiftRpm, flashMs);
        dash.setUdpMode(mode == Receiver.MODE_UDP);
        dash.setLocalIp(Discovery.localIpv4());
        dash.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettings();
            }
        });
        setContentView(dash);

        goImmersive();
        startReceiver();
    }

    @Override
    protected void onResume() {
        super.onResume();
        goImmersive();
    }

    private void goImmersive() {
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onDestroy() {
        stopReceiver();
        super.onDestroy();
    }

    // ------------------------------------------------------------- приёмник

    private void startReceiver() {
        stopReceiver();
        Receiver r = new Receiver(mode, host, port, this);
        Thread th = new Thread(r, "beamdash-rx");
        th.setDaemon(true);
        receiver = r;
        rxThread = th;
        th.start();
    }

    private void stopReceiver() {
        Receiver r = receiver;
        if (r != null) r.stop();
        receiver = null;
        rxThread = null;
    }

    @Override
    public void onTelemetry(Telemetry t) {
        dash.setTelemetry(t);
    }

    @Override
    public void onStatus(final String text, final boolean ok) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                dash.setStatus(text, ok);
            }
        });
    }

    // ------------------------------------------------------------- настройки

    private void showSettings() {
        final float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (18 * dp);

        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(pad, pad, pad, pad);
        ll.setBackgroundColor(0xFF11151B);

        TextView hint = new TextView(this);
        hint.setText("Обычно менять ничего не надо — оставь адрес auto.\n"
                + "Приложение само находит relay: сначала по кабелю, потом в сети.");
        hint.setTextColor(0xFF8A93A3);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setPadding(0, 0, 0, (int) (14 * dp));
        ll.addView(hint);

        final RadioGroup rg = new RadioGroup(this);
        final int idTcp = View.generateViewId();
        final int idUdp = View.generateViewId();
        final RadioButton rbTcp = new RadioButton(this);
        rbTcp.setText("TCP — через relay (кабель / Wi-Fi)");
        rbTcp.setId(idTcp);
        rbTcp.setTextColor(0xFFE9EDF3);
        final RadioButton rbUdp = new RadioButton(this);
        rbUdp.setText("UDP — напрямую по Wi-Fi (без программ)");
        rbUdp.setId(idUdp);
        rbUdp.setTextColor(0xFFE9EDF3);
        rg.addView(rbTcp);
        rg.addView(rbUdp);
        rg.check(mode == Receiver.MODE_TCP ? idTcp : idUdp);
        ll.addView(rg);

        TextView lHost = new TextView(this);
        lHost.setText("Адрес (только для TCP)");
        lHost.setTextColor(0xFF8A93A3);
        lHost.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lHost.setPadding(0, (int) (10 * dp), 0, 0);
        ll.addView(lHost);

        final EditText etHost = new EditText(this);
        etHost.setText(host);
        etHost.setInputType(InputType.TYPE_CLASS_TEXT);
        etHost.setTextColor(0xFFE9EDF3);
        ll.addView(etHost);

        TextView lPort = new TextView(this);
        lPort.setText("Порт");
        lPort.setTextColor(0xFF8A93A3);
        lPort.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lPort.setPadding(0, (int) (10 * dp), 0, 0);
        ll.addView(lPort);

        final EditText etPort = new EditText(this);
        etPort.setText(String.valueOf(port));
        etPort.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPort.setTextColor(0xFFE9EDF3);
        ll.addView(etPort);

        TextView dashHead = new TextView(this);
        dashHead.setText("Приборы");
        dashHead.setTextColor(0xFFE9EDF3);
        dashHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        dashHead.setPadding(0, (int) (20 * dp), 0, 0);
        ll.addView(dashHead);

        TextView lRed = new TextView(this);
        lRed.setText("Красная зона, оборотов.\nДля дизеля поставь 4500, иначе полоса не доходит до конца.");
        lRed.setTextColor(0xFF8A93A3);
        lRed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lRed.setPadding(0, (int) (6 * dp), 0, 0);
        ll.addView(lRed);

        final EditText etRed = new EditText(this);
        etRed.setText(String.valueOf(Math.round(redline)));
        etRed.setInputType(InputType.TYPE_CLASS_NUMBER);
        etRed.setTextColor(0xFFE9EDF3);
        ll.addView(etRed);

        final CheckBox cbImp = new CheckBox(this);
        cbImp.setText("Имперские единицы: мили/ч, °F, psi");
        cbImp.setTextColor(0xFFE9EDF3);
        cbImp.setChecked(imperial);
        ll.addView(cbImp);

        TextView lShift = new TextView(this);
        lShift.setText("Обороты переключения. С них экран начинает мигать инверсией цветов.\n"
                + "Оставь 0 — тогда мигает на красной зоне.");
        lShift.setTextColor(0xFF8A93A3);
        lShift.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lShift.setPadding(0, (int) (14 * dp), 0, 0);
        ll.addView(lShift);

        final EditText etShift = new EditText(this);
        etShift.setText(String.valueOf(Math.round(shiftRpm)));
        etShift.setInputType(InputType.TYPE_CLASS_NUMBER);
        etShift.setTextColor(0xFFE9EDF3);
        ll.addView(etShift);

        TextView lFlash = new TextView(this);
        lFlash.setText("Интервал мигания, миллисекунды. Меньше — чаще. Обычно 100–200.");
        lFlash.setTextColor(0xFF8A93A3);
        lFlash.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lFlash.setPadding(0, (int) (12 * dp), 0, 0);
        ll.addView(lFlash);

        final EditText etFlash = new EditText(this);
        etFlash.setText(String.valueOf(flashMs));
        etFlash.setInputType(InputType.TYPE_CLASS_NUMBER);
        etFlash.setTextColor(0xFFE9EDF3);
        ll.addView(etFlash);

        // при смене режима подставляем типовой порт
        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int id) {
                int cur;
                try {
                    cur = Integer.parseInt(etPort.getText().toString().trim());
                } catch (Exception e) {
                    cur = -1;
                }
                if (cur == 4444 || cur == 4445) {
                    etPort.setText(id == idTcp ? "4445" : "4444");
                }
            }
        });

        // в горизонтальной ориентации настроек много — пусть прокручивается
        ScrollView scroller = new ScrollView(this);
        scroller.addView(ll);

        new AlertDialog.Builder(this)
                .setTitle("Настройки")
                .setView(scroller)
                .setPositiveButton("Применить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        mode = rg.getCheckedRadioButtonId() == idTcp
                                ? Receiver.MODE_TCP : Receiver.MODE_UDP;

                        String h = etHost.getText().toString().trim();
                        if (h.isEmpty()) h = "127.0.0.1";
                        host = h;

                        int p;
                        try {
                            p = Integer.parseInt(etPort.getText().toString().trim());
                        } catch (Exception e) {
                            p = mode == Receiver.MODE_TCP ? 4445 : 4444;
                        }
                        port = p;

                        float rl;
                        try {
                            rl = Float.parseFloat(etRed.getText().toString().trim());
                        } catch (Exception e) {
                            rl = 7000f;
                        }
                        redline = rl;
                        imperial = cbImp.isChecked();

                        float sr;
                        try {
                            sr = Float.parseFloat(etShift.getText().toString().trim());
                        } catch (Exception e) {
                            sr = 0f;
                        }
                        shiftRpm = sr;

                        int fm;
                        try {
                            fm = Integer.parseInt(etFlash.getText().toString().trim());
                        } catch (Exception e) {
                            fm = 120;
                        }
                        flashMs = fm;

                        dash.setUnits(redline, imperial);
                        dash.setShift(shiftRpm, flashMs);
                        dash.setUdpMode(mode == Receiver.MODE_UDP);
                        dash.setLocalIp(Discovery.localIpv4());

                        prefs.edit()
                                .putInt(P_MODE, mode)
                                .putString(P_HOST, host)
                                .putInt(P_PORT, port)
                                .putFloat(P_REDLINE, redline)
                                .putBoolean(P_IMPERIAL, imperial)
                                .putFloat(P_SHIFT_RPM, shiftRpm)
                                .putInt(P_FLASH_MS, flashMs)
                                .apply();

                        startReceiver();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
