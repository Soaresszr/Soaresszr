package com.soares.soaresszr;

import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Voz neural do GOAT (Piper "faber", pt-BR) rodando no próprio celular com sherpa-onnx.
 * JS: Capacitor.Plugins.PiperTts.init() / speak({text, speed}) / stop()
 */
@CapacitorPlugin(name = "PiperTts")
public class PiperTtsPlugin extends Plugin {
    private static final String TAG = "PiperTts";
    private static final String DIR = "piper";
    private static final String MODEL = "pt_BR-faber-medium.onnx";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile OfflineTts tts;
    private volatile String initError = null;
    private volatile AudioTrack track;
    private volatile int generation = 0;

    @Override
    public void load() {
        worker.execute(this::ensureReady);
    }

    private synchronized void ensureReady() {
        if (tts != null || initError != null) return;
        try {
            AssetManager am = getContext().getAssets();
            File dataDir = new File(getContext().getFilesDir(), "espeak-ng-data");
            File marker = new File(dataDir, ".ok-1");
            if (!marker.exists()) {
                copyAssetDir(am, DIR + "/espeak-ng-data", dataDir);
                marker.createNewFile();
            }
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(DIR + "/" + MODEL);
            vits.setTokens(DIR + "/tokens.txt");
            vits.setDataDir(dataDir.getAbsolutePath());
            vits.setLengthScale(0.95f);
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
            model.setProvider("cpu");
            OfflineTtsConfig config = new OfflineTtsConfig();
            config.setModel(model);
            config.setMaxNumSentences(1);
            tts = new OfflineTts(am, config);
            Log.i(TAG, "Voz pronta, sampleRate=" + tts.sampleRate());
        } catch (Throwable t) {
            initError = String.valueOf(t.getMessage());
            Log.e(TAG, "Falha ao iniciar a voz", t);
        }
    }

    private void copyAssetDir(AssetManager am, String src, File dst) throws Exception {
        String[] list = am.list(src);
        if (list == null || list.length == 0) {
            dst.getParentFile().mkdirs();
            try (InputStream in = am.open(src); OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return;
        }
        dst.mkdirs();
        for (String name : list) copyAssetDir(am, src + "/" + name, new File(dst, name));
    }

    @PluginMethod
    public void init(PluginCall call) {
        worker.execute(() -> {
            ensureReady();
            JSObject r = new JSObject();
            r.put("ready", tts != null);
            if (initError != null) r.put("error", initError);
            call.resolve(r);
        });
    }

    @PluginMethod
    public void speak(PluginCall call) {
        final String text = call.getString("text", "");
        final float speed = call.getFloat("speed", 1.0f);
        final int myGen = ++generation;
        stopTrack();
        worker.execute(() -> {
            ensureReady();
            if (tts == null) { call.reject("voz indisponível: " + initError); return; }
            AudioTrack t = null;
            try {
                // Fala em fluxo: a primeira frase começa a tocar enquanto as próximas são geradas.
                int rate = tts.sampleRate();
                long written = 0;
                for (String part : sentences(text)) {
                    if (myGen != generation) break;
                    GeneratedAudio audio = tts.generate(part, 0, speed);
                    if (myGen != generation) break;
                    float[] smp = audio.getSamples();
                    if (smp == null || smp.length == 0) continue;
                    if (t == null) {
                        t = new AudioTrack.Builder()
                                .setAudioAttributes(new AudioAttributes.Builder()
                                        .setUsage(BtAudio.ativo ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_ASSISTANT)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                                .setAudioFormat(new AudioFormat.Builder()
                                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                        .setSampleRate(rate)
                                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                                .setBufferSizeInBytes(Math.max(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 2, rate * 2))
                                .setTransferMode(AudioTrack.MODE_STREAM)
                                .build();
                        track = t;
                        t.play();
                    }
                    t.write(smp, 0, smp.length, AudioTrack.WRITE_BLOCKING);
                    written += smp.length;
                }
                if (t != null) {
                    // espera terminar de tocar (ou ser interrompida), com limite de tempo para nunca travar
                    long deadline = System.currentTimeMillis() + (written * 1000L / rate) + 1500;
                    while (myGen == generation && t.getPlaybackHeadPosition() < written && System.currentTimeMillis() < deadline) Thread.sleep(30);
                    Thread.sleep(60);
                }
                JSObject r = new JSObject();
                r.put("interrupted", myGen != generation);
                call.resolve(r);
            } catch (Throwable e) {
                call.reject("erro na voz: " + e.getMessage());
            } finally {
                if (t != null) {
                    try { t.stop(); } catch (Exception ignored) {}
                    t.release();
                    if (track == t) track = null;
                }
            }
        });
    }

    @PluginMethod
    public void stop(PluginCall call) {
        generation++;
        stopTrack();
        call.resolve();
    }

    private static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("[^.!?;\\n]+[.!?;]*").matcher(text);
        StringBuilder cur = new StringBuilder();
        while (m.find()) {
            String s = m.group().trim();
            if (s.isEmpty()) continue;
            if (cur.length() > 0) cur.append(' ');
            cur.append(s);
            if (cur.length() > (out.isEmpty() ? 1 : 120)) { out.add(cur.toString()); cur.setLength(0); }
        }
        if (cur.length() > 0) out.add(cur.toString());
        if (out.isEmpty() && !text.trim().isEmpty()) out.add(text.trim());
        return out;
    }

    private void play(float[] samples, int rate, int myGen) throws InterruptedException {
        if (samples == null || samples.length == 0) return;
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(BtAudio.ativo ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(Math.max(min, samples.length * 4))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build();
        t.write(samples, 0, samples.length, AudioTrack.WRITE_BLOCKING);
        track = t;
        t.play();
        long ms = (long) (samples.length * 1000L / rate) + 80;
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end && myGen == generation) Thread.sleep(30);
        try { t.stop(); } catch (Exception ignored) {}
        t.release();
        if (track == t) track = null;
    }

    private void stopTrack() {
        AudioTrack t = track;
        if (t != null) { try { t.pause(); t.flush(); } catch (Exception ignored) {} }
    }
}
