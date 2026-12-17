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

    void fireUrgente(String nome, String texto) {
        try { JSObject o = new JSObject(); o.put("nome", nome); o.put("texto", texto); notifyListeners("urgente", o); } catch (Exception ignored) {}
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

    // ---------- resposta automática do WhatsApp ----------
    @PluginMethod
    public void autoConfig(PluginCall call) {
        SharedPreferences sp = getContext().getSharedPreferences(AutoResposta.PREFS, android.content.Context.MODE_PRIVATE);
        SharedPreferences.Editor e = sp.edit();
        boolean ativo = call.getBoolean("ativo", sp.getBoolean("ativo", false));
        e.putBoolean("ativo", ativo);
        if (call.getData().has("ausente")) {
            boolean aus = call.getBoolean("ausente", false);
            if (aus && !sp.getBoolean("ausente", false)) e.putLong("desde", System.currentTimeMillis());
            e.putBoolean("ausente", aus);
        }
        if (call.getData().has("quando")) e.putString("quando", call.getString("quando", "manual"));
        if (call.getData().has("ocupado")) { try { e.putString("ocupado", call.getArray("ocupado").toString()); } catch (Exception ignored) {} }
        if (call.getData().has("agendaModo")) e.putString("agendaModo", call.getString("agendaModo", "aprovar"));
        if (call.getData().has("expediente")) { try { e.putString("expediente", call.getObject("expediente").toString()); } catch (Exception ignored) {} }
        if (call.getData().has("filtro")) e.putString("filtro", call.getString("filtro", "todos"));
        if (call.getData().has("contatos")) { try { e.putString("contatos", call.getArray("contatos").toString()); } catch (Exception ignored) {} }
        if (ativo) {
            // as chaves ficam só na área privada do app, para responder com o app fechado
            if (call.getData().has("groq")) e.putString("groq", call.getString("groq", ""));
            if (call.getData().has("anth")) e.putString("anth", call.getString("anth", ""));
            if (call.getData().has("gm")) e.putString("gm", call.getString("gm", ""));
            if (call.getData().has("am")) e.putString("am", call.getString("am", ""));
        } else {
            e.remove("groq").remove("anth").putBoolean("ausente", false);
        }
        e.apply();
        autoStatus(call);
    }

    @PluginMethod
    public void autoStatus(PluginCall call) {
        try {
            SharedPreferences sp = getContext().getSharedPreferences(AutoResposta.PREFS, android.content.Context.MODE_PRIVATE);
            JSObject r = new JSObject();
            r.put("ativo", sp.getBoolean("ativo", false));
            r.put("ausente", sp.getBoolean("ausente", false));
            r.put("quando", sp.getString("quando", "manual"));
            r.put("filtro", sp.getString("filtro", "todos"));
            r.put("agenda", new JSArray(sp.getString("agenda", "[]")));
            r.put("compromissos", new JSArray(sp.getString("compromissos", "[]")));
            r.put("agendaModo", sp.getString("agendaModo", "aprovar"));
            r.put("expediente", new JSObject(sp.getString("expediente", "{\"ini\":13,\"fim\":22,\"dias\":[0,1,2,3,4,5,6]}")));
            r.put("contatos", new JSArray(sp.getString("contatos", "[]")));
            r.put("desde", sp.getLong("desde", 0));
            r.put("temChave", !sp.getString("groq", "").isEmpty() || !sp.getString("anth", "").isEmpty());
            r.put("log", new JSArray(sp.getString("log", "[]")));
            r.put("leitor", enabled());
            r.put("diag", new JSArray(sp.getString("diag", "[]")));
            call.resolve(r);
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }

    @PluginMethod
    public void autoLimpar(PluginCall call) {
        getContext().getSharedPreferences(AutoResposta.PREFS, android.content.Context.MODE_PRIVATE).edit().putString("log", "[]").putString("diag", "[]").apply();
        call.resolve();
    }

    @PluginMethod
    public void autoTeste(PluginCall call) {
        final SharedPreferences sp = getContext().getSharedPreferences(AutoResposta.PREFS, android.content.Context.MODE_PRIVATE);
        new Thread(() -> {
            String r = AutoResposta.teste(sp);
            JSObject o = new JSObject();
            o.put("texto", r);
            call.resolve(o);
        }).start();
    }

    @PluginMethod
    public void autoAgendaOk(PluginCall call) {
        getContext().getSharedPreferences(AutoResposta.PREFS, android.content.Context.MODE_PRIVATE).edit().putString("agenda", "[]").apply();
        call.resolve();
    }

    @PluginMethod
    public void autoDecidir(PluginCall call) {
        final long id = call.getLong("id", 0L);
        final String acao = call.getString("acao", "confirmar");
        final android.content.Context ctx = getContext();
        new Thread(() -> {
            String r = AutoResposta.decidir(ctx, id, acao);
            JSObject o = new JSObject();
            o.put("r", r);
            call.resolve(o);
        }).start();
    }
}
