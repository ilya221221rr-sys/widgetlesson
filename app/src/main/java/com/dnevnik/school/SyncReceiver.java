package com.dnevnik.school;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Запускает синхронизацию по таймеру и обновляет виджеты после неё. */
public class SyncReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SyncManager sync = new SyncManager(context);
        sync.sync(new SyncManager.Listener() {
            @Override
            public void onProgress(String message) {
            }

            @Override
            public void onDone(boolean ok, String error) {
                WidgetProvider.updateAll(context);
            }
        });
    }
}
