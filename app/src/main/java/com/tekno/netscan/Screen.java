package com.tekno.netscan;

import android.view.View;

/** Una pestaña de la app. */
abstract class Screen {
    abstract View view();

    /** Se llama cada vez que la pestaña se muestra. */
    void onShow() { }
}
