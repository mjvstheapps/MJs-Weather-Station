package com.gathin.weatherstation;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/**
 * The station full screen from its tile or card. Back leaves; OK or Menu slides the settings panel out over the running
 * station, which then takes the remote until it is closed.
 */
public class StationActivity extends Activity {
    /** An extra that asks for the settings panel. */
    static final String SETTINGS = "settings";

    private Station station;
    private boolean openSettings;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        openSettings = state == null && getIntent().getBooleanExtra(SETTINGS, false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!intent.getBooleanExtra(SETTINGS, false)) return;
        if (station != null) station.view.menu().open();
        else openSettings = true;
    }

    @Override
    protected void onStart() {
        super.onStart();
        station = new Station(this);
        setContentView(station.view);
        station.view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        station.start();
        if (openSettings) station.view.menu().open();
        openSettings = false;
    }

    @Override
    protected void onStop() {
        if (station != null) station.stop();
        station = null;
        super.onStop();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (station == null) return super.onKeyDown(keyCode, event);
        if (station.view.menu().isOpen()) {
            boolean ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER;
            if (ok && event.getRepeatCount() > 0) return true;
            return station.view.menu().key(keyCode, event.getUnicodeChar()) || super.onKeyDown(keyCode, event);
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SETTINGS:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // A held OK repeats; only the first press opens the panel.
                if (event.getRepeatCount() == 0) station.view.menu().open();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                station.view.prevPage();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                station.view.nextPage();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                station.view.resumeAuto();
                return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                station.skipSong();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }
}
