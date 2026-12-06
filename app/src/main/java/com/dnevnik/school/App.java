package com.dnevnik.school;

import android.app.Application;

/** Точка входа приложения: инициализация хранилища и таймера синхронизации. */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        DataStore store = new DataStore(this);
        if (store.hasToken()) {
            Alarms.arm(this);
            // Первичная синхронизация после установки/перезагрузки.
            new SyncManager(this).sync(new SyncManager.Listener() {
                @Override
                public void onProgress(String message) {
                }

                @Override
                public void onDone(boolean ok, String error) {
                    WidgetProvider.updateAll(App.this);
                }
            });
        }
    }
}
