package com.local.tvlauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Launcher minimalista para Android TV: só mostra os apps instalados.
 * Não usa internet, não tem recomendações, canais nem anúncios.
 *
 * Controles: OK abre o app; segurar OK (ou botão Menu) abre opções do app
 * (mover, ocultar, informações).
 */
public class MainActivity extends Activity {

    private static final String TAG = "InicioLimpo";
    private static final String PREFS = "launcher";
    /** Cor da borda de seleção (âmbar). Troque aqui para mudar o destaque. */
    private static final int FOCUS_COLOR = 0xFFFFB300;
    private static final String K_ORDER = "order";
    private static final String K_HIDDEN = "hidden";

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    static final class AppEntry {
        String pkg;
        CharSequence label;
        Drawable banner;
        Drawable icon;
        Intent launch;
    }

    private SharedPreferences prefs;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> visible = new ArrayList<>();
    private final Map<String, View> cardViews = new HashMap<>();

    private LinearLayout grid;
    private ScrollView scroll;
    private TextView hiddenButton;
    private String focusPkg;
    private boolean resumed;

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // App instalado/removido/atualizado: recarrega a grade se estiver na tela.
            if (resumed) reload();
        }
    };

    /**
     * ScrollView que, ao rolar até o item focado, deixa uma margem em volta dele
     * para o card ampliado e a borda de foco não serem cortados.
     */
    static final class TvScrollView extends ScrollView {
        private final int margin;

        TvScrollView(Context c, int margin) {
            super(c);
            this.margin = margin;
        }

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
            Rect r = new Rect(rect);
            r.top -= margin;
            r.bottom += margin;
            return super.computeScrollDeltaToGetChildRectOnScreen(r);
        }
    }

    // ---------------------------------------------------------------- ciclo de vida

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        setContentView(buildRoot());

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(packageReceiver, f);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(packageReceiver);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        reload();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Botão Home apertado já estando na tela inicial: volta para o primeiro app.
        if (intent != null && intent.hasCategory(Intent.CATEGORY_HOME) && hasWindowFocus()) {
            focusPkg = visible.isEmpty() ? null : visible.get(0).pkg;
            if (scroll != null) scroll.scrollTo(0, 0);
        }
    }

    @Override
    public void onBackPressed() {
        // Como tela inicial, "Voltar" não faz nada. Em modo de teste, sai normalmente.
        if (!isDefaultHome()) super.onBackPressed();
    }

    /**
     * OK nos cards: soltar rápido = abrir o app; segurar (o controle passa a repetir
     * a tecla após ~0,5 s) = menu de opções. Tratado aqui para funcionar igual em
     * qualquer controle, sem depender do long-press padrão das views.
     */
    private boolean okHeldOnCard;
    private boolean okLongHandled;

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A;
        View f = getCurrentFocus();
        boolean onCard = f != null && f.getTag() instanceof String;
        if (ok && (onCard || okHeldOnCard)) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (ev.getRepeatCount() == 0 && !ev.isLongPress()) {
                    okHeldOnCard = true;
                    okLongHandled = false;
                } else if (okHeldOnCard && !okLongHandled) {
                    okLongHandled = true;
                    AppEntry e = onCard ? find((String) f.getTag()) : null;
                    // O "soltar" vai para a janela do menu, então zera o estado já aqui.
                    okHeldOnCard = false;
                    if (e != null) showOptions(e);
                }
                return true;
            }
            if (ev.getAction() == KeyEvent.ACTION_UP) {
                boolean wasLong = okLongHandled;
                boolean held = okHeldOnCard;
                okHeldOnCard = false;
                okLongHandled = false;
                if (held && !wasLong && onCard) {
                    AppEntry e = find((String) f.getTag());
                    if (e != null) launch(e);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            View f = getCurrentFocus();
            if (f != null && f.getTag() instanceof String) {
                AppEntry e = find((String) f.getTag());
                if (e != null) {
                    showOptions(e);
                    return true;
                }
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------------------------------------------------------- interface

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private View buildRoot() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0B1220, 0xFF16233A, 0xFF0E1A2B}));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        // Sem padding lateral aqui: a área de rolagem ocupa a largura toda e recorta
        // o conteúdo nos próprios limites, para a grade não passar por cima do relógio.
        col.setPadding(0, dp(32), 0, 0);
        root.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));

        // Barra superior: relógio/data à esquerda, botões à direita.
        LinearLayout top = new LinearLayout(this);
        top.setPadding(dp(48), 0, dp(48), 0);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("HH:mm");
        time.setTextColor(Color.WHITE);
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d 'de' MMMM");
        date.setFormat12Hour("EEEE, d 'de' MMMM");
        date.setTextColor(0xB3FFFFFF);
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        clockBox.addView(time);
        clockBox.addView(date);
        top.addView(clockBox, new LinearLayout.LayoutParams(0, WRAP, 1f));

        hiddenButton = pillButton("Apps ocultos", new View.OnClickListener() {
            @Override public void onClick(View v) { showHiddenDialog(); }
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        hlp.rightMargin = dp(16);
        top.addView(hiddenButton, hlp);

        TextView settings = pillButton("Configurações", new View.OnClickListener() {
            @Override public void onClick(View v) { openSettings(); }
        });
        top.addView(settings, new LinearLayout.LayoutParams(WRAP, WRAP));
        col.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView title = new TextView(this);
        title.setText("Apps");
        title.setTextColor(0xCCFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setPadding(dp(48), dp(24), dp(48), dp(4));
        col.addView(title, new LinearLayout.LayoutParams(MATCH, WRAP));

        scroll = new TvScrollView(this, dp(16));
        // O card ampliado pode usar o padding da área de rolagem; quem recorta é o
        // contêiner "col" (clipChildren padrão = true), nos limites da área de rolagem.
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setPadding(dp(48), dp(12), dp(48), dp(40));
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return root;
    }

    private TextView pillButton(String text, View.OnClickListener listener) {
        final TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setPadding(dp(20), dp(10), dp(20), dp(10));
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnClickListener(listener);
        t.setBackground(pillBg(false));
        t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                if (has) Log.i(TAG, "foco: " + t.getText());
                t.setBackground(pillBg(has));
                t.setTextColor(has ? 0xFF0B1220 : Color.WHITE);
            }
        });
        return t;
    }

    private GradientDrawable pillBg(boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor(focused ? 0xFFFFFFFF : 0x26FFFFFF);
        return g;
    }

    private void rebuildGrid() {
        grid.removeAllViews();
        cardViews.clear();

        int widthPx = getResources().getDisplayMetrics().widthPixels - dp(96);
        int gap = dp(20);
        int cols = Math.max(3, Math.round(widthPx / (float) dp(180)));
        int cardW = (widthPx - gap * (cols - 1)) / cols;
        int cardH = Math.round(cardW * 9f / 16f);

        LinearLayout row = null;
        for (int i = 0; i < visible.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
                rlp.bottomMargin = dp(10);
                grid.addView(row, rlp);
            }
            View card = makeCard(visible.get(i), cardW, cardH);
            card.setId(View.generateViewId());
            // Último card da linha (ou da lista): "→" não pula para outra área da tela.
            if (i % cols == cols - 1 || i == visible.size() - 1) card.setNextFocusRightId(card.getId());
            // Primeiro card da linha: "←" fica parado.
            if (i % cols == 0) card.setNextFocusLeftId(card.getId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, WRAP);
            if (i % cols != 0) lp.leftMargin = gap;
            row.addView(card, lp);
        }

        if (visible.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Nenhum app visível. Use \"Apps ocultos\" para mostrar de novo.");
            empty.setTextColor(0xB3FFFFFF);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            grid.addView(empty);
        }

        int hidden = hiddenCount();
        hiddenButton.setVisibility(hidden > 0 ? View.VISIBLE : View.GONE);
        hiddenButton.setText("Apps ocultos (" + hidden + ")");

        View target = focusPkg != null ? cardViews.get(focusPkg) : null;
        if (target == null && !visible.isEmpty()) target = cardViews.get(visible.get(0).pkg);
        if (target != null) {
            final View t = target;
            t.post(new Runnable() { @Override public void run() { t.requestFocus(); } });
        }
    }

    private View makeCard(final AppEntry e, int w, int h) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setFocusable(true);
        item.setClickable(true);
        item.setLongClickable(true);
        item.setClipChildren(false);
        item.setClipToPadding(false);
        item.setTag(e.pkg);
        item.setContentDescription(e.label);

        final FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(0xFF24324A);
        box.setBackground(bg);
        box.setClipToOutline(true);

        if (e.banner != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(e.banner);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            box.addView(iv, new FrameLayout.LayoutParams(MATCH, MATCH));
        } else {
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setGravity(Gravity.CENTER);
            inner.setPadding(dp(8), dp(6), dp(8), dp(6));
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(e.icon);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            inner.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView name = new TextView(this);
            name.setText(e.label);
            name.setTextColor(Color.WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(4), 0, 0);
            inner.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
            box.addView(inner, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        // Moldura em volta do card: a borda de foco fica POR FORA do banner, separada
        // por um respiro do fundo escuro. Assim ela contrasta com o fundo da tela,
        // não com o banner (que pode ser branco, colorido etc.).
        final int stroke = dp(3), gapPx = dp(3), pad = stroke + gapPx;
        final FrameLayout frame = new FrameLayout(this);
        frame.setPadding(pad, pad, pad, pad);
        frame.setClipChildren(false);
        frame.addView(box, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(w + 2 * pad, h + 2 * pad);
        flp.setMargins(-pad, -pad, -pad, -pad); // o card continua com o mesmo tamanho na grade
        item.addView(frame, flp);

        final GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(dp(10) + pad);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(stroke, FOCUS_COLOR);

        final TextView label = new TextView(this);
        label.setText(e.label);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setPadding(0, dp(10), 0, 0);
        label.setAlpha(0f);
        // Cards sem banner já mostram o nome dentro; o rótulo de baixo fica invisível
        // (mas ocupa o mesmo espaço, para as linhas ficarem alinhadas).
        final boolean showLabel = e.banner != null;
        item.addView(label, new LinearLayout.LayoutParams(MATCH, WRAP));

        item.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                float s = has ? 1.08f : 1f;
                frame.animate().scaleX(s).scaleY(s).setDuration(120).start();
                frame.setBackground(has ? ring : null);
                if (showLabel) label.animate().alpha(has ? 1f : 0f).setDuration(120).start();
                if (has) {
                    focusPkg = e.pkg;
                    Log.i(TAG, "foco: " + e.label);
                }
            }
        });
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launch(e); }
        });
        item.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { showOptions(e); return true; }
        });

        cardViews.put(e.pkg, item);
        return item;
    }

    // ---------------------------------------------------------------- dados

    private void reload() {
        loadApps();
        rebuildGrid();
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> byPkg = new HashMap<>();
        // Primeiro apps de TV (com banner); depois apps de celular que não têm versão TV.
        addFrom(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, byPkg);
        addFrom(pm, Intent.CATEGORY_LAUNCHER, byPkg);

        List<String> order = readList(K_ORDER);
        final Map<String, Integer> pos = new HashMap<>();
        for (int i = 0; i < order.size(); i++) pos.put(order.get(i), i);

        List<AppEntry> sorted = new ArrayList<>(byPkg.values());
        Collections.sort(sorted, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry a, AppEntry b) {
                Integer pa = pos.get(a.pkg), pb = pos.get(b.pkg);
                if (pa != null && pb != null) return pa - pb;
                if (pa != null) return -1;
                if (pb != null) return 1;
                return a.label.toString().compareToIgnoreCase(b.label.toString());
            }
        });

        Set<String> hidden = new HashSet<>(readList(K_HIDDEN));
        allApps.clear();
        allApps.addAll(sorted);
        visible.clear();
        for (AppEntry e : sorted) if (!hidden.contains(e.pkg)) visible.add(e);
        Log.i(TAG, "apps: " + allApps.size() + " (visíveis " + visible.size() + ")");
    }

    private void addFrom(PackageManager pm, String category, Map<String, AppEntry> out) {
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || getPackageName().equals(ai.packageName) || out.containsKey(ai.packageName)) {
                continue;
            }
            AppEntry e = new AppEntry();
            e.pkg = ai.packageName;
            e.label = ri.loadLabel(pm);
            try {
                e.banner = ai.loadBanner(pm);
            } catch (Exception ignored) {
                e.banner = null;
            }
            e.icon = ri.loadIcon(pm);
            e.launch = new Intent(Intent.ACTION_MAIN)
                    .addCategory(category)
                    .setComponent(new ComponentName(ai.packageName, ai.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            out.put(e.pkg, e);
        }
    }

    private List<String> readList(String key) {
        String raw = prefs.getString(key, "");
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : Arrays.asList(raw.split(","))) if (!s.isEmpty()) out.add(s);
        return out;
    }

    private void writeList(String key, List<String> list) {
        prefs.edit().putString(key, TextUtils.join(",", list)).apply();
    }

    private AppEntry find(String pkg) {
        for (AppEntry e : allApps) if (e.pkg.equals(pkg)) return e;
        return null;
    }

    private int hiddenCount() {
        Set<String> hidden = new HashSet<>(readList(K_HIDDEN));
        int n = 0;
        for (AppEntry e : allApps) if (hidden.contains(e.pkg)) n++;
        return n;
    }

    // ---------------------------------------------------------------- ações

    private void launch(AppEntry e) {
        focusPkg = e.pkg;
        try {
            startActivity(e.launch);
        } catch (Exception ex) {
            Toast.makeText(this, "Não foi possível abrir " + e.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void showOptions(final AppEntry e) {
        final int idx = visible.indexOf(e);
        String[] items = {
                "Abrir",
                "Mover para o início",
                "Mover para a esquerda",
                "Mover para a direita",
                "Mover para o fim",
                "Ocultar",
                "Informações do app"
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(e.label)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        switch (which) {
                            case 0: launch(e); break;
                            case 1: move(idx, 0); break;
                            case 2: move(idx, idx - 1); break;
                            case 3: move(idx, idx + 1); break;
                            case 4: move(idx, visible.size() - 1); break;
                            case 5: hide(e); break;
                            case 6: openAppInfo(e.pkg); break;
                            default: break;
                        }
                    }
                })
                .show();
    }

    private void move(int from, int to) {
        if (from < 0 || to < 0 || to >= visible.size() || from == to) return;
        AppEntry e = visible.remove(from);
        visible.add(to, e);
        saveOrder();
        focusPkg = e.pkg;
        rebuildGrid();
    }

    private void saveOrder() {
        List<String> keys = new ArrayList<>();
        for (AppEntry a : visible) keys.add(a.pkg);
        for (AppEntry a : allApps) if (!keys.contains(a.pkg)) keys.add(a.pkg);
        writeList(K_ORDER, keys);
    }

    private void hide(AppEntry e) {
        List<String> h = readList(K_HIDDEN);
        if (!h.contains(e.pkg)) h.add(e.pkg);
        writeList(K_HIDDEN, h);
        int idx = visible.indexOf(e);
        visible.remove(e);
        focusPkg = visible.isEmpty() ? null : visible.get(Math.min(Math.max(idx, 0), visible.size() - 1)).pkg;
        rebuildGrid();
        if (visible.isEmpty()) hiddenButton.requestFocus();
    }

    private void showHiddenDialog() {
        final List<String> h = readList(K_HIDDEN);
        final List<AppEntry> list = new ArrayList<>();
        for (AppEntry a : allApps) if (h.contains(a.pkg)) list.add(a);
        if (list.isEmpty()) {
            Toast.makeText(this, "Nenhum app oculto", Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] names = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).label;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Mostrar novamente")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        AppEntry a = list.get(which);
                        h.remove(a.pkg);
                        writeList(K_HIDDEN, h);
                        focusPkg = a.pkg;
                        reload();
                    }
                })
                .show();
    }

    private void openSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            Toast.makeText(this, "Configurações indisponíveis", Toast.LENGTH_SHORT).show();
        }
    }

    private void openAppInfo(String pkg) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            Toast.makeText(this, "Não foi possível abrir as informações", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isDefaultHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }
}
