package com.dt.controljvc;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.ConsumerIrManager;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Control remoto infrarrojo para TV JVC.
 * - Protocolo JVC (dirección 0x03) por defecto, o NEC (muchas JVC nuevas fabricadas por terceros).
 * - Mantén presionado cualquier botón para cambiar su código.
 * - Menú > "Buscar código de encendido" para probar códigos uno por uno.
 */
public class MainActivity extends Activity {

    private static final int FREQ = 38000;
    private static final int PROTO_JVC = 0, PROTO_NEC = 1;

    private ConsumerIrManager ir;
    private SharedPreferences prefs;
    private TextView status;

    // id -> {etiqueta, código por defecto JVC (hex)}
    private static final Map<String, String[]> KEYS = new LinkedHashMap<>();
    static {
        KEYS.put("power", new String[]{"⏻", "17"});
        KEYS.put("input", new String[]{"INPUT", "13"});
        KEYS.put("mute", new String[]{"🔇", "1C"});
        KEYS.put("volup", new String[]{"VOL +", "1E"});
        KEYS.put("up", new String[]{"▲", "7B"});
        KEYS.put("chup", new String[]{"CH +", "19"});
        KEYS.put("left", new String[]{"◀", "7D"});
        KEYS.put("ok", new String[]{"OK", "7F"});
        KEYS.put("right", new String[]{"▶", "7E"});
        KEYS.put("voldn", new String[]{"VOL −", "1F"});
        KEYS.put("down", new String[]{"▼", "7C"});
        KEYS.put("chdn", new String[]{"CH −", "18"});
        KEYS.put("menu", new String[]{"MENU", "7A"});
        KEYS.put("back", new String[]{"↩", "1A"});
        KEYS.put("info", new String[]{"INFO", "04"});
        for (int i = 1; i <= 9; i++) KEYS.put("n" + i, new String[]{"" + i, String.format("%02X", 0x20 + i)});
        KEYS.put("n0", new String[]{"0", "20"});
    }

    private static final String[][] ROWS = {
            {"power", "input", "mute"},
            {"volup", "up", "chup"},
            {"left", "ok", "right"},
            {"voldn", "down", "chdn"},
            {"menu", "back", "info"},
            {"n1", "n2", "n3"},
            {"n4", "n5", "n6"},
            {"n7", "n8", "n9"},
            {null, "n0", null},
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("control", MODE_PRIVATE);
        ir = (ConsumerIrManager) getSystemService(Context.CONSUMER_IR_SERVICE);
        buildUi();
        if (ir == null || !ir.hasIrEmitter()) {
            status.setText("⚠ Este celular no tiene emisor infrarrojo");
            status.setTextColor(Color.rgb(255, 120, 100));
        }
    }

    // ---------- Interfaz ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(18, 18, 22));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(24));
        sv.addView(root);

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 0, 0, dp(12));
        updateStatus();
        root.addView(status);

        for (String[] row : ROWS) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (String id : row) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(64), 1f);
                lp.setMargins(dp(6), dp(6), dp(6), dp(6));
                if (id == null) { r.addView(new View(this), lp); continue; }
                r.addView(makeButton(id), lp);
            }
            root.addView(r);
        }
        setContentView(sv);
    }

    private Button makeButton(final String id) {
        Button bt = new Button(this);
        bt.setText(KEYS.get(id)[0]);
        bt.setTextSize(18);
        bt.setAllCaps(false);
        bt.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        int c = id.equals("power") ? Color.rgb(190, 40, 40)
                : id.equals("ok") ? Color.rgb(40, 110, 200) : Color.rgb(48, 48, 58);
        bg.setColor(c);
        bt.setBackground(bg);
        bt.setOnClickListener(v -> send(getCode(id), KEYS.get(id)[0]));
        bt.setOnLongClickListener(v -> { editCode(id); return true; });
        return bt;
    }

    private void updateStatus() {
        if (status == null) return;
        status.setText("Protocolo: " + (proto() == PROTO_JVC ? "JVC" : "NEC")
                + "  ·  Dirección: 0x" + Integer.toHexString(addr()).toUpperCase()
                + "\nMantén presionado un botón para cambiar su código");
    }

    // ---------- Ajustes guardados ----------
    private int proto() { return prefs.getInt("proto", PROTO_JVC); }
    private int addr() { return prefs.getInt("addr", 0x03); }

    private int getCode(String id) {
        return prefs.getInt("code_" + id, Integer.parseInt(KEYS.get(id)[1], 16));
    }

    // ---------- Envío IR ----------
    private void send(int cmd, String label) {
        if (ir == null || !ir.hasIrEmitter()) {
            Toast.makeText(this, "No hay emisor IR", Toast.LENGTH_SHORT).show();
            return;
        }
        int[] pattern = proto() == PROTO_JVC ? jvc(addr(), cmd) : nec(addr(), cmd);
        try {
            ir.transmit(FREQ, pattern);
            vibrate();
        } catch (Exception e) {
            Toast.makeText(this, "Error IR: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void vibrate() {
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v == null) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(25, 120));
        else v.vibrate(25);
    }

    private static void bits(List<Integer> p, int value, int count, int mark, int zero, int one) {
        for (int i = 0; i < count; i++) {
            p.add(mark);
            p.add(((value >> i) & 1) == 1 ? one : zero);
        }
    }

    private static int[] toArray(List<Integer> p) {
        int[] a = new int[p.size()];
        for (int i = 0; i < a.length; i++) a[i] = p.get(i);
        return a;
    }

    /** Protocolo JVC: cabecera 8.4/4.2 ms, 8 bits dirección + 8 bits comando (LSB primero). */
    static int[] jvc(int addr, int cmd) {
        List<Integer> p = new ArrayList<>();
        p.add(8400); p.add(4200);
        bits(p, addr & 0xFF, 8, 526, 524, 1574);
        bits(p, cmd & 0xFF, 8, 526, 524, 1574);
        p.add(526);
        // Repetición sin cabecera (las TV JVC suelen esperar 2 tramas)
        p.add(20000);
        bits(p, addr & 0xFF, 8, 526, 524, 1574);
        bits(p, cmd & 0xFF, 8, 526, 524, 1574);
        p.add(526);
        return toArray(p);
    }

    /** Protocolo NEC: cabecera 9/4.5 ms, dirección, ~dirección (o extendida), comando, ~comando. */
    static int[] nec(int addr, int cmd) {
        List<Integer> p = new ArrayList<>();
        p.add(9000); p.add(4500);
        if (addr > 0xFF) {
            bits(p, addr & 0xFF, 8, 562, 562, 1687);
            bits(p, (addr >> 8) & 0xFF, 8, 562, 562, 1687);
        } else {
            bits(p, addr, 8, 562, 562, 1687);
            bits(p, ~addr & 0xFF, 8, 562, 562, 1687);
        }
        bits(p, cmd & 0xFF, 8, 562, 562, 1687);
        bits(p, ~cmd & 0xFF, 8, 562, 562, 1687);
        p.add(562);
        return toArray(p);
    }

    // ---------- Diálogos ----------
    private EditText hexField(String value) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        e.setText(value);
        e.setSelectAllOnFocus(true);
        return e;
    }

    private Integer parseHex(String s, int max) {
        try {
            int v = Integer.parseInt(s.trim().replace("0x", "").replace("0X", ""), 16);
            return (v >= 0 && v <= max) ? v : null;
        } catch (Exception e) { return null; }
    }

    private void editCode(String id) {
        EditText e = hexField(String.format("%02X", getCode(id)));
        new AlertDialog.Builder(this)
                .setTitle("Código de " + KEYS.get(id)[0] + " (hex)")
                .setView(e)
                .setPositiveButton("Guardar", (d, w) -> {
                    Integer v = parseHex(e.getText().toString(), 0xFF);
                    if (v == null) { Toast.makeText(this, "Código inválido", Toast.LENGTH_SHORT).show(); return; }
                    prefs.edit().putInt("code_" + id, v).apply();
                })
                .setNeutralButton("Probar", (d, w) -> {
                    Integer v = parseHex(e.getText().toString(), 0xFF);
                    if (v != null) send(v, "");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void settingsDialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        TextView t = new TextView(this);
        t.setText("Dirección del dispositivo (hex). JVC clásico = 03. Para NEC prueba 00, 01, 04, 40, 80, 7F00…");
        l.addView(t);
        EditText e = hexField(Integer.toHexString(addr()).toUpperCase());
        l.addView(e);
        final int[] chosen = {proto()};
        new AlertDialog.Builder(this)
                .setTitle("Protocolo y dirección")
                .setSingleChoiceItems(new String[]{"JVC (TV JVC clásicas)", "NEC (muchas JVC nuevas)"},
                        proto(), (d, w) -> chosen[0] = w)
                .setView(l)
                .setPositiveButton("Guardar", (d, w) -> {
                    Integer a = parseHex(e.getText().toString(), 0xFFFF);
                    if (a == null) { Toast.makeText(this, "Dirección inválida", Toast.LENGTH_SHORT).show(); return; }
                    prefs.edit().putInt("proto", chosen[0]).putInt("addr", a).apply();
                    updateStatus();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Envía códigos de 00 a FF uno por uno hasta que la TV reaccione (se apague). */
    private void scanDialog() {
        final int[] code = {0};
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(12), dp(20), dp(12));
        TextView info = new TextView(this);
        info.setText("Apunta a la TV encendida y toca \"Enviar siguiente\". Cuando la TV se apague (o reaccione), toca \"¡Funcionó!\".");
        l.addView(info);
        TextView cur = new TextView(this);
        cur.setTextSize(28);
        cur.setGravity(Gravity.CENTER);
        cur.setPadding(0, dp(12), 0, dp(12));
        cur.setText("Próximo: 0x00");
        l.addView(cur);
        Button next = new Button(this);
        next.setText("Enviar siguiente");
        l.addView(next);
        next.setOnClickListener(v -> {
            send(code[0], "");
            cur.setText("Enviado: 0x" + String.format("%02X", code[0]));
            code[0] = (code[0] + 1) & 0xFF;
        });
        Button again = new Button(this);
        again.setText("Repetir el último");
        l.addView(again);
        again.setOnClickListener(v -> send((code[0] - 1) & 0xFF, ""));

        new AlertDialog.Builder(this)
                .setTitle("Buscar código de encendido")
                .setView(l)
                .setPositiveButton("¡Funcionó!", (d, w) -> {
                    int found = (code[0] - 1) & 0xFF;
                    prefs.edit().putInt("code_power", found).apply();
                    Toast.makeText(this, "Encendido = 0x" + String.format("%02X", found), Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    // ---------- Menú ----------
    @Override
    public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Protocolo y dirección");
        m.add(0, 2, 0, "Buscar código de encendido");
        m.add(0, 3, 0, "Restablecer códigos JVC");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: settingsDialog(); return true;
            case 2: scanDialog(); return true;
            case 3:
                prefs.edit().clear().apply();
                updateStatus();
                Toast.makeText(this, "Códigos restablecidos", Toast.LENGTH_SHORT).show();
                return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
