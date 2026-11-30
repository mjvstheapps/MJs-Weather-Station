package com.gathin.weatherstation;

import android.service.dreams.DreamService;

/** The TV's screensaver: the station. Any key wakes the TV, as a screensaver should. */
public class StationDream extends DreamService {
    private Station station;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        station = new Station(this);
        setContentView(station.view);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (station != null) station.start();
    }

    @Override
    public void onDreamingStopped() {
        if (station != null) station.stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        if (station != null) station.stop();
        station = null;
        super.onDetachedFromWindow();
    }
}
