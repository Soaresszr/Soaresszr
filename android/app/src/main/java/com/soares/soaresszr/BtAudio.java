package com.soares.soaresszr;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;

/**
 * Leva o microfone e a voz do Soares para o relógio / fone Bluetooth
 * quando ele é chamado pelo botão do aparelho. Desliga sozinho depois.
 */
class BtAudio {
    static volatile boolean ativo = false;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Context ctxApp;
    private static final Runnable FIM = () -> { if (ctxApp != null) desligar(ctxApp); };

    static void ligar(Context ctx) {
        try {
            ctxApp = ctx.getApplicationContext();
            AudioManager am = (AudioManager) ctxApp.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            boolean ok = false;
            if (Build.VERSION.SDK_INT >= 31) {
                List<AudioDeviceInfo> devs = am.getAvailableCommunicationDevices();
                for (AudioDeviceInfo d : devs) {
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                        ok = am.setCommunicationDevice(d);
                        break;
                    }
                }
            }
            if (!ok) {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                am.startBluetoothSco();
                am.setBluetoothScoOn(true);
                ok = true;
            }
            ativo = ok;
            H.removeCallbacks(FIM);
            H.postDelayed(FIM, 90_000);   // segurança: nunca prende o áudio
        } catch (Exception e) {
            Log.w("GOAT", "Bluetooth do relógio indisponível", e);
            ativo = false;
        }
    }

    static void desligar(Context ctx) {
        H.removeCallbacks(FIM);
        if (!ativo) return;
        ativo = false;
        try {
            AudioManager am = (AudioManager) ctx.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            try { am.setBluetoothScoOn(false); am.stopBluetoothSco(); } catch (Exception ignored) {}
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception ignored) {}
    }

    /** Mantém ligado enquanto a conversa continua. */
    static void renovar() {
        if (!ativo) return;
        H.removeCallbacks(FIM);
        H.postDelayed(FIM, 90_000);
    }
}
