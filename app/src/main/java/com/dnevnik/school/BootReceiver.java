package com.dnevnik.school;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Переставляет таймер синхронизации после перезагрузки телефона. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Alarms.arm(context);
    }
}
