package com.dnevnik.school;

import android.content.Context;
import android.view.View;

/** Экран в главном активити (переключается вкладками). */
public interface Screen {
    /** Создать корневую вью (вызывается один раз). */
    View create(Context ctx);

    /** Показать/обновить данные (вызывается при активации и после синхронизации). */
    void onShow();
}
