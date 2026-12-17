package com.soares.soaresszr;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

/**
 * Liga/desliga a escuta da palavra "Soares" com o app fechado.
 * JS: Capacitor.Plugins.WakeWord.start() / stop() / resume() / status() / openOverlaySettings()
 * Evento: "wake" quando ouviu "Soares".
 */
@CapacitorPlugin(
        name = "WakeWord",
        permissions = {
                @Permission(alias = "mic", strings = { Manifest.permission.RECORD_AUDIO }),
                @Permission(alias = "notif", strings = { "android.permission.POST_NOTIFICATIONS" })
        }
)
public class WakeWordPlugin extends Plugin {
    static WakeWordPlugin instance;

    @Override
    public void load() {
        instance = this;
    }

    void fireWake() {
        notifyListeners("wake", new JSObject(), true);
    }

    void fireStopped() {
        notifyListeners("stopped", new JSObject(), false);
    }

    @PluginMethod
    public void start(PluginCall call) {
        if (getPermissionState("mic") != PermissionState.GRANTED) {
            requestPermissionForAlias("mic", call, "afterMic");
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && getPermissionState("notif") != PermissionState.GRANTED) {
            requestPermissionForAlias("notif", call, "afterNotif");
            return;
        }
        doStart(call);
    }

    @PermissionCallback
    private void afterMic(PluginCall call) {
        if (getPermissionState("mic") != PermissionState.GRANTED) {
            call.reject("sem permissão do microfone");
            return;
        }
        start(call);
    }

    @PermissionCallback
    private void afterNotif(PluginCall call) {
        doStart(call); // funciona mesmo sem notificação liberada
    }

    private void doStart(PluginCall call) {
        try {
            Intent s = new Intent(getContext(), WakeService.class);
            ContextCompat.startForegroundService(getContext(), s);
            call.resolve(status());
        } catch (Exception e) {
            call.reject("não consegui ligar a escuta: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getContext().stopService(new Intent(getContext(), WakeService.class));
        call.resolve();
    }

    @PluginMethod
    public void assistente(PluginCall call) {
        boolean padrao = false;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm = getContext().getSystemService(android.app.role.RoleManager.class);
                padrao = rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT);
            }
        } catch (Exception ignored) {}
        com.getcapacitor.JSObject o = new com.getcapacitor.JSObject();
        o.put("padrao", padrao);
        call.resolve(o);
    }

    @PluginMethod
    public void abrirAssistente(PluginCall call) {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
        } catch (Exception e) {
            Intent i = new Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
        }
        call.resolve();
    }

    @PluginMethod
    public void btFim(PluginCall call) {
        BtAudio.desligar(getContext());
        call.resolve();
    }

    @PluginMethod
    public void btStatus(PluginCall call) {
        com.getcapacitor.JSObject o = new com.getcapacitor.JSObject();
        o.put("ativo", BtAudio.ativo);
        call.resolve(o);
    }

    @PluginMethod
    public void pause(PluginCall call) {
        WakeService.pause();
        call.resolve();
    }

    @PluginMethod
    public void resume(PluginCall call) {
        WakeService.resume();
        call.resolve();
    }

    @PluginMethod
    public void status(PluginCall call) {
        call.resolve(status());
    }

    private JSObject status() {
        JSObject r = new JSObject();
        r.put("running", WakeService.running);
        r.put("overlay", Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(getContext()));
        r.put("pendingWake", WakeService.pendingWake);
        WakeService.pendingWake = false;
        return r;
    }

    @PluginMethod
    public void openOverlaySettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getContext().getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }
}
