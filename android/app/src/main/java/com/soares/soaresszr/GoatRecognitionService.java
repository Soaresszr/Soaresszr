package com.soares.soaresszr;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import java.util.List;

/**
 * O Android exige que o assistente tenha um reconhecedor de voz.
 * Este só repassa tudo para o reconhecedor do Google, então o ditado
 * do celular continua funcionando igual.
 */
public class GoatRecognitionService extends RecognitionService {
    private SpeechRecognizer real;

    private ComponentName alvo() {
        List<ResolveInfo> l = getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
        ComponentName melhor = null;
        for (ResolveInfo r : l) {
            ServiceInfo si = r.serviceInfo;
            if (si == null || si.packageName.equals(getPackageName())) continue;
            ComponentName cn = new ComponentName(si.packageName, si.name);
            if (si.packageName.equals("com.google.android.googlequicksearchbox")) return cn;
            if (melhor == null || si.packageName.equals("com.google.android.tts")) melhor = cn;
        }
        return melhor;
    }

    @Override
    protected void onStartListening(Intent intent, final Callback cb) {
        ComponentName cn = alvo();
        if (cn == null) { try { cb.error(SpeechRecognizer.ERROR_CLIENT); } catch (RemoteException ignored) {} return; }
        if (real != null) real.destroy();
        real = SpeechRecognizer.createSpeechRecognizer(this, cn);
        real.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle p) { try { cb.readyForSpeech(p); } catch (RemoteException ignored) {} }
            @Override public void onBeginningOfSpeech() { try { cb.beginningOfSpeech(); } catch (RemoteException ignored) {} }
            @Override public void onRmsChanged(float v) { try { cb.rmsChanged(v); } catch (RemoteException ignored) {} }
            @Override public void onBufferReceived(byte[] b) { try { cb.bufferReceived(b); } catch (RemoteException ignored) {} }
            @Override public void onEndOfSpeech() { try { cb.endOfSpeech(); } catch (RemoteException ignored) {} }
            @Override public void onError(int e) { try { cb.error(e); } catch (RemoteException ignored) {} }
            @Override public void onResults(Bundle r) { try { cb.results(r); } catch (RemoteException ignored) {} }
            @Override public void onPartialResults(Bundle r) { try { cb.partialResults(r); } catch (RemoteException ignored) {} }
            @Override public void onEvent(int t, Bundle p) {}
        });
        real.startListening(intent);
    }

    @Override protected void onStopListening(Callback cb) { if (real != null) real.stopListening(); }
    @Override protected void onCancel(Callback cb) { if (real != null) real.cancel(); }
    @Override public void onDestroy() { if (real != null) { real.destroy(); real = null; } super.onDestroy(); }
}
