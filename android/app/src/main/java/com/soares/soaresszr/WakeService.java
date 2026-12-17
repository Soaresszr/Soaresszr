package com.soares.soaresszr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Fica ouvindo a palavra "Soares" mesmo com o app fechado (serviço em primeiro plano,
 * com uma notificação fixa). Usa o Vosk, que reconhece voz no próprio celular, sem internet
 * e sem bipes. Quando ouve "Soares", solta o microfone e traz o app para a frente.
 */
public class WakeService extends Service implements RecognitionListener {
    private static final String TAG = "SoaresWake";
    private static final String CHANNEL = "soares_escuta";
    private static final int NOTIF_ID = 4711;
    private static final Pattern WAKE = Pattern.compile("\\b(soares|suares|soaris|soarez|soars|soar es|goat|gout|gote|goti|gotti|goats)\\b");

    static volatile boolean running = false;
    static volatile boolean pendingWake = false;
    private static WakeService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Model model;
    private SpeechService speech;
    private final Runnable safetyResume = this::listen;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        running = true;
        createChannel();
        Notification n = buildNotification("Ouvindo… diga “GOAT” ou “Soares”");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIF_ID, n);
        }
        StorageService.unpack(this, "vosk-pt", "vosk", m -> {
            model = m;
            listen();
        }, e -> {
            Log.e(TAG, "Não consegui carregar o modelo de voz", e);
            stopSelf();
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "PARAR".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    /** Volta a ouvir (chamado pelo app depois de responder). */
    static void resume() {
        WakeService s = instance;
        if (s != null) s.main.post(s::listen);
    }

    /** Solta o microfone para o app usar (botão de falar), e volta sozinho depois. */
    static void pause() {
        WakeService s = instance;
        if (s != null) s.main.post(() -> {
            s.releaseMic();
            s.main.removeCallbacks(s.safetyResume);
            s.main.postDelayed(s.safetyResume, 60000);
        });
    }

    private void listen() {
        main.removeCallbacks(safetyResume);
        if (model == null || speech != null) return;
        try {
            Recognizer rec = new Recognizer(model, 16000.0f);
            speech = new SpeechService(rec, 16000.0f);
            speech.startListening(this);
        } catch (Exception e) {
            Log.e(TAG, "Falha ao abrir o microfone", e);
            speech = null;
            main.postDelayed(this::listen, 5000);
        }
    }

    private void releaseMic() {
        SpeechService s = speech;
        speech = null;
        if (s != null) {
            try { s.stop(); } catch (Exception ignored) {}
            try { s.shutdown(); } catch (Exception ignored) {}
        }
    }

    private void check(String json) {
        if (speech == null || json == null) return;
        String text;
        try {
            JSONObject o = new JSONObject(json);
            text = o.optString("partial", o.optString("text", ""));
        } catch (Exception e) {
            text = json;
        }
        String t = Normalizer.normalize(text.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        if (!WAKE.matcher(t).find()) return;
        Log.i(TAG, "Ouvi: " + t);
        releaseMic();
        wake();
        // se o app não devolver o microfone, volta a ouvir sozinho
        main.postDelayed(safetyResume, 45000);
    }

    private void wake() {
        pendingWake = true;
        WakeWordPlugin p = WakeWordPlugin.instance;
        if (p != null) p.fireWake();
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(MainActivity.EXTRA_WAKE, true);
        try {
            if (Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(this) || MainActivity.inForeground) {
                startActivity(i);
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "Não deu para abrir o app direto", e);
        }
        // sem permissão de sobrepor: mostra um aviso para tocar
        PendingIntent pi = PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("GOAT")
                .setContentText("Pois não, chefe? Toque para falar.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_ID + 1, n);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "GOAT ouvindo", NotificationManager.IMPORTANCE_HIGH);
            c.setDescription("Mostra quando o GOAT está ouvindo o próprio nome");
            c.setSound(null, null);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(c);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, WakeService.class).setAction("PARAR");
        PendingIntent ps = PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("GOAT")
                .setContentText(text)
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(pi)
                .addAction(0, "Parar de ouvir", ps)
                .build();
    }

    @Override public void onPartialResult(String hypothesis) { check(hypothesis); }
    @Override public void onResult(String hypothesis) { check(hypothesis); }
    @Override public void onFinalResult(String hypothesis) { check(hypothesis); }
    @Override public void onError(Exception e) {
        Log.e(TAG, "Erro ao ouvir", e);
        releaseMic();
        main.postDelayed(this::listen, 3000);
    }
    @Override public void onTimeout() { releaseMic(); listen(); }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        releaseMic();
        if (model != null) { try { model.close(); } catch (Exception ignored) {} }
        running = false;
        instance = null;
        WakeWordPlugin p = WakeWordPlugin.instance;
        if (p != null) p.fireStopped();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
