package com.soares.soaresszr;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Botões "Confirmar" / "Recusar" da notificação de compromisso. */
public class DecisaoReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent i) {
        final long id = i.getLongExtra("id", 0);
        final boolean ok = i.getBooleanExtra("ok", false);
        final PendingResult pr = goAsync();
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try { AutoResposta.decidir(app, id, ok ? "confirmar" : "recusar"); }
            finally { pr.finish(); }
        }).start();
    }
}
