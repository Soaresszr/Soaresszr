package com.soares.soaresszr;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    static final String EXTRA_WAKE = "soares_wake";
    static volatile boolean inForeground = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(PiperTtsPlugin.class);
        registerPlugin(WakeWordPlugin.class);
        registerPlugin(AtualizadorPlugin.class);
        registerPlugin(NotificacoesPlugin.class);
        registerPlugin(ControlePlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        handleWake(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWake(intent);
    }

    @Override
    public void onResume() {
        super.onResume();
        inForeground = true;
    }

    @Override
    public void onPause() {
        inForeground = false;
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(false);
            setTurnScreenOn(false);
        }
        super.onPause();
    }

    /** Quando chamado pela palavra "Soares", aparece até com a tela bloqueada. */
    private void handleWake(Intent intent) {
        if (intent == null) return;
        String act = intent.getAction();
        boolean assist = Intent.ACTION_ASSIST.equals(act) || Intent.ACTION_VOICE_COMMAND.equals(act)
                || "android.speech.action.VOICE_SEARCH_HANDS_FREE".equals(act);
        if (assist) {
            // chamado pelo botão do relógio/fone: usa o microfone e o alto-falante dele
            if (!Intent.ACTION_ASSIST.equals(act)) BtAudio.ligar(this);
            intent.setAction(Intent.ACTION_MAIN);
            intent.putExtra(EXTRA_WAKE, true);
        }
        if (!intent.getBooleanExtra(EXTRA_WAKE, false)) return;
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        intent.removeExtra(EXTRA_WAKE);
        WakeWordPlugin p = WakeWordPlugin.instance;
        if (p != null) p.fireWake();
    }
}
