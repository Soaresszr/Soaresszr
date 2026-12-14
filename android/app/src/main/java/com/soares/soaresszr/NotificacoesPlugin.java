package com.soares.soaresszr;

import android.app.Notification;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Bundle;
import android.content.SharedPreferences;

import androidx.core.app.NotificationManagerCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * JS: Capacitor.Plugins.Notificacoes.status() / abrirConfig() / listar({desde}) / limpar()
 * Evento "nova" quando chega uma notificação com o app aberto.
 */
@CapacitorPlugin(name = "Notificacoes")
public class NotificacoesPlugin extends Plugin {
    static NotificacoesPlugin instance;

    @Override
    public void load() { instance = this; }

    void fireNova(JSONObject o) {
        try { notifyListeners("nova", JSObject.fromJSONObject(o)); } catch (Exception ignored) {}
    }

    private boolean enabled() {
        return NotificationManagerCompat.getEnabledListenerPackages(getContext()).contains(getContext().getPackageName());
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject r = new JSObject();
        r.put("ativo", enabled());
        call.resolve(r);
    }

    @PluginMethod
    public void abrirConfig(PluginCall call) {
        try {
            Intent i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }

    @PluginMethod
    public void listar(PluginCall call) {
        long desde = call.getLong("desde", 0L);
        try {
            SharedPreferences sp = getContext().getSharedPreferences(NotificationService.PREFS, android.content.Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString("items", "[]"));
            JSArray out = new JSArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.optLong("t") > desde) out.put(o);
            }
            JSObject r = new JSObject();
            r.put("itens", out);
            r.put("ativo", enabled());
            call.resolve(r);
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }

    @PluginMethod
    public void responder(PluginCall call) {
        String id = call.getString("id", "");
        String texto = call.getString("texto", "");
        Notification.Action a;
        synchronized (NotificationService.respostas) { a = NotificationService.respostas.get(id); }
        if (a == null) { call.reject("essa conversa não pode mais ser respondida por aqui"); return; }
        try {
            RemoteInput[] ris = a.getRemoteInputs();
            Intent fill = new Intent();
            Bundle b = new Bundle();
            for (RemoteInput ri : ris) b.putCharSequence(ri.getResultKey(), texto);
            RemoteInput.addResultsToIntent(ris, fill, b);
            a.actionIntent.send(getContext(), 0, fill);
            call.resolve();
        } catch (Exception e) {
            call.reject("não consegui responder: " + e.getMessage());
        }
    }

    @PluginMethod
    public void limpar(PluginCall call) {
        getContext().getSharedPreferences(NotificationService.PREFS, android.content.Context.MODE_PRIVATE).edit().putString("items", "[]").apply();
        call.resolve();
    }
}
