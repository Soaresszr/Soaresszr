package com.soares.soaresszr;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.provider.AlarmClock;
import android.provider.Settings;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Controle do celular por voz: lanterna, volume, silencioso/vibrar/normal, não perturbe e alarme.
 * JS: Capacitor.Plugins.Controle.lanterna({ligar}) / volume({nivel}|{passo}) / modo({modo}) / naoPerturbe({ligar}) / alarme({hora,minuto,texto})
 */
@CapacitorPlugin(name = "Controle")
public class ControlePlugin extends Plugin {

    @PluginMethod
    public void lanterna(PluginCall call) {
        boolean on = call.getBoolean("ligar", true);
        try {
            CameraManager cm = (CameraManager) getContext().getSystemService(Context.CAMERA_SERVICE);
            String id = null;
            for (String c : cm.getCameraIdList()) {
                Boolean f = cm.getCameraCharacteristics(c).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f) { id = c; break; }
            }
            if (id == null) { call.reject("este celular não tem lanterna"); return; }
            cm.setTorchMode(id, on);
            call.resolve();
        } catch (Exception e) {
            call.reject("não consegui mexer na lanterna: " + e.getMessage());
        }
    }

    @PluginMethod
    public void volume(PluginCall call) {
        AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        Integer nivel = call.getInt("nivel");
        Integer passo = call.getInt("passo");
        int target = cur;
        if (nivel != null) target = Math.round(max * Math.max(0, Math.min(100, nivel)) / 100f);
        else if (passo != null) target = cur + Math.round(max * passo / 100f);
        target = Math.max(0, Math.min(max, target));
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI);
        JSObject r = new JSObject();
        r.put("nivel", Math.round(target * 100f / max));
        call.resolve(r);
    }

    private boolean pedirAcessoNaoPerturbe(PluginCall call) {
        NotificationManager nm = (NotificationManager) getContext().getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm.isNotificationPolicyAccessGranted()) return false;
        try {
            getContext().startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {}
        JSObject r = new JSObject();
        r.put("precisaPermissao", true);
        call.resolve(r);
        return true;
    }

    @PluginMethod
    public void modo(PluginCall call) {
        String modo = call.getString("modo", "normal");
        AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        try {
            if ("silencioso".equals(modo)) {
                if (pedirAcessoNaoPerturbe(call)) return;
                am.setRingerMode(AudioManager.RINGER_MODE_SILENT);
            } else if ("vibrar".equals(modo)) {
                am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
            } else {
                am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
            }
            call.resolve(new JSObject());
        } catch (SecurityException e) {
            if (!pedirAcessoNaoPerturbe(call)) call.reject("sem permissão");
        }
    }

    @PluginMethod
    public void naoPerturbe(PluginCall call) {
        boolean on = call.getBoolean("ligar", true);
        if (pedirAcessoNaoPerturbe(call)) return;
        NotificationManager nm = (NotificationManager) getContext().getSystemService(Context.NOTIFICATION_SERVICE);
        nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
        call.resolve(new JSObject());
    }

    @PluginMethod
    public void alarme(PluginCall call) {
        try {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, call.getInt("hora", 7))
                    .putExtra(AlarmClock.EXTRA_MINUTES, call.getInt("minuto", 0))
                    .putExtra(AlarmClock.EXTRA_MESSAGE, call.getString("texto", "GOAT"))
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("não consegui criar o alarme: " + e.getMessage());
        }
    }
}
