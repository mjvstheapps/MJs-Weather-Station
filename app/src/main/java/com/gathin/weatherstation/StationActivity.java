package com.gathin.weatherstation;

import android.app.Activity;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;

/** The station full screen from its tile or card. Back leaves; OK or Menu opens the settings. */
public class StationActivity extends Activity {
    private Station station;

    @Override
    protected void onStart() {
        super.onStart();
        station = new Station(this);
        setContentView(station.view);
        station.view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        station.start();
    }

    @Override
    protected void onStop() {
        if (station != null) station.stop();
        station = null;
        super.onStop();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        if (station != null) {
            switch (keyCode) {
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
                default:
                    break;
            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
