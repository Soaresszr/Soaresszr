package com.soares.soaresszr;

import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;

/** Quando o Android chama o assistente, abre o GOAT já ouvindo. */
public class GoatSessionService extends VoiceInteractionSessionService {
    @Override
    public VoiceInteractionSession onNewSession(Bundle args) {
        return new VoiceInteractionSession(this) {
            @Override
            public void onShow(Bundle a, int flags) {
                super.onShow(a, flags);
                Context c = getContext();
                try {
                    if (temFoneBluetooth(c)) BtAudio.ligar(c);
                    Intent i = new Intent(c, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    i.putExtra(MainActivity.EXTRA_WAKE, true);
                    startAssistantActivity(i);
                } catch (Exception e) {
                    try {
                        Intent i = new Intent(c, MainActivity.class);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        i.putExtra(MainActivity.EXTRA_WAKE, true);
                        c.startActivity(i);
                    } catch (Exception ignored) {}
                }
                hide();
            }
        };
    }

    static boolean temFoneBluetooth(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            if (Build.VERSION.SDK_INT >= 31) {
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices())
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true;
                return false;
            }
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS))
                if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true;
        } catch (Exception ignored) {}
        return false;
    }
}
