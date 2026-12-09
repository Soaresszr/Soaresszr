package com.soares.soaresszr;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Baixa a versão nova do GOAT e abre a tela de instalação do Android.
 * JS: Capacitor.Plugins.Atualizador.baixarEInstalar({url})
 */
@CapacitorPlugin(name = "Atualizador")
public class AtualizadorPlugin extends Plugin {

    @PluginMethod
    public void baixarEInstalar(PluginCall call) {
        String url = call.getString("url");
        if (url == null || url.isEmpty()) { call.reject("sem endereço"); return; }
        Context ctx = getContext();
        DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url))
                    .setTitle("GOAT")
                    .setDescription("Baixando a versão nova")
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, "GOAT-" + System.currentTimeMillis() + ".apk");
            final long id = dm.enqueue(r);
            BroadcastReceiver rcv = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    long got = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (got != id) return;
                    try { c.unregisterReceiver(this); } catch (Exception ignored) {}
                    boolean ok = false;
                    try (Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id))) {
                        if (cur != null && cur.moveToFirst()) {
                            int st = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                            ok = st == DownloadManager.STATUS_SUCCESSFUL;
                        }
                    } catch (Exception ignored) {}
                    if (!ok) { call.reject("o download falhou"); return; }
                    try {
                        Uri apk = dm.getUriForDownloadedFile(id);
                        Intent install = new Intent(Intent.ACTION_VIEW)
                                .setDataAndType(apk, "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        c.startActivity(install);
                        JSObject res = new JSObject();
                        res.put("ok", true);
                        call.resolve(res);
                    } catch (Exception e) {
                        call.reject("não consegui abrir a instalação: " + e.getMessage());
                    }
                }
            };
            ContextCompat.registerReceiver(ctx, rcv, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED);
        } catch (Exception e) {
            call.reject("não consegui baixar: " + e.getMessage());
        }
    }
}
