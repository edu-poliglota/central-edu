package com.edupoliglota.central;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Recebe a resposta do instalador e refaz a agenda depois que a própria central se atualiza. */
public final class Resultado extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) Central.get(c).agendar(true);
        else if (i.hasExtra("id")) Central.get(c).resultado(i);
    }
}
