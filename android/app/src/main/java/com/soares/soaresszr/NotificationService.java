package com.soares.soaresszr;

import android.app.Notification;
import android.app.RemoteInput;
import java.util.LinkedHashMap;
import java.util.Map;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Guarda as notificações que chegam no celular (só no aparelho) para o Soares
 * poder contar as mais importantes. Precisa do "Acesso a notificações" ligado.
 */
public class NotificationService extends NotificationListenerService {
    static final String PREFS = "goat_notif";
    static final int MAX = 150;
    // ações de "responder" das notificações recentes (só em memória)
    static final Map<String, Notification.Action> respostas = new LinkedHashMap<String, Notification.Action>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Notification.Action> e) { return size() > 80; }
    };

    private android.content.BroadcastReceiver tela;

    @Override
    public void onListenerConnected() {
        try {
            if (tela != null) return;
            tela = new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, android.content.Intent i) {
                    AutoResposta.telaDesligouEm = android.content.Intent.ACTION_SCREEN_OFF.equals(i.getAction()) ? System.currentTimeMillis() : 0;
                }
            };
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_SCREEN_OFF);
            f.addAction(android.content.Intent.ACTION_SCREEN_ON);
            registerReceiver(tela, f);
        } catch (Exception ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        try { if (tela != null) unregisterReceiver(tela); } catch (Exception ignored) {}
        tela = null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(getPackageName())) return;
            if (pkg.equals("android") || pkg.startsWith("com.android.systemui") || pkg.equals("com.google.android.gms")) return;
            Notification n = sbn.getNotification();
            if (sbn.isOngoing()) return;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            Bundle ex = n.extras;
            String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            String text = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (text.isEmpty()) text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            if (title.isEmpty() && text.isEmpty()) return;
            String app = appName(this, pkg);
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("app", app);
            o.put("pkg", pkg);
            o.put("title", cut(title, 120));
            o.put("text", cut(text, 400));
            o.put("cat", n.category == null ? "" : n.category);
            o.put("id", sbn.getKey());
            Notification.Action reply = null;
            if (n.actions != null) for (Notification.Action a : n.actions) {
                RemoteInput[] ri = a.getRemoteInputs();
                if (ri != null && ri.length > 0) { reply = a; break; }
            }
            if (reply != null) { synchronized (respostas) { respostas.put(sbn.getKey(), reply); } o.put("resp", true); }
            if (AutoResposta.APPS.contains(pkg)) AutoResposta.talvez(this, sbn, reply);
            synchronized (NotificationService.class) {
                SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                JSONArray arr = new JSONArray(sp.getString("items", "[]"));
                // evita repetir a mesma notificação atualizada várias vezes
                for (int i = Math.max(0, arr.length() - 15); i < arr.length(); i++) {
                    JSONObject p = arr.getJSONObject(i);
                    if (pkg.equals(p.optString("pkg")) && title.equals(p.optString("title")) && o.optString("text").equals(p.optString("text"))) return;
                }
                arr.put(o);
                JSONArray keep = new JSONArray();
                for (int i = Math.max(0, arr.length() - MAX); i < arr.length(); i++) keep.put(arr.get(i));
                sp.edit().putString("items", keep.toString()).apply();
            }
            NotificacoesPlugin p = NotificacoesPlugin.instance;
            if (p != null) p.fireNova(o);
        } catch (Exception ignored) {}
    }

    private static String str(CharSequence c) { return c == null ? "" : c.toString().trim(); }
    private static String cut(String s, int n) { return s.length() > n ? s.substring(0, n) + "…" : s; }

    static String appName(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (Exception e) {
            return pkg;
        }
    }
}
