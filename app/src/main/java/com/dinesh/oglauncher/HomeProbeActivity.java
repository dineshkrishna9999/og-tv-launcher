package com.dinesh.oglauncher;

import android.app.Activity;
import android.os.Bundle;

/** Re-emits the foreground window event if Google Home appeared before the observer bound at boot. */
public final class HomeProbeActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().post(this::finish);
    }
}
