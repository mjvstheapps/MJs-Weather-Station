# MJ's Weather Station

A screensaver that looks like a cable weather channel from the 1990s, with live data from the US National Weather
Service. Pages take turns after an intro card, what matters now first:

- a weather alert page, only while an alert is out for the place: what is happening, until when, and what to do;
- current conditions beside a "sky cam", with temperature, "feels like", humidity, dew point, wind, an estimated UV
  index, pressure with a rising/falling arrow, and visibility;
- what to wear for the feels-like, with a figure dressed for it and the temperature every three hours (see below);
- a 12-hour temperature chart;
- a 12-hour chance-of-precipitation chart, with the peak call-out, when some hour ahead has a chance of 20% or more;
- a Doppler radar loop of one to six hours, with a time-line from the oldest frame's time up to NOW;
- the towns around the place, up to six, each with its sky, temperature, wind, distance and direction;
- the local forecast for the next three periods, each under its icon and name, apricot for a day and blue for a night,
  with its high or low and rain chance at the right, and the high, the low, the chance of rain and the wind picked out
  in their own colours in the Weather Service's wording;
- a five-day extended forecast: each day's sky, high and low with a bar on a scale shared
  across the week, the forecast's few words for the day and the night, rain chance and wind;
- a five-day day planner that grades each day for being outdoors and flags the best one, with its score, high and
  low, the forecast's few words for the day, rain chance and wind (see below);
- an almanac: the sun's path across today's sky with first light, sunrise, solar noon, sunset and last light, the
  length of the day and how it changed since yesterday, tonight's moon and the dates of the next four phases;
- a short station ident between cycles.

The intro card and the ident share the station's logo, drawn in a 1990s style: a tilted teal-to-grape tile with a hard
magenta shadow, a sun in sunglasses breaking out of its corner, a cloud and a lightning bolt, then "MJ's" in extruded
airbrushed chrome and "WEATHER STATION" on a slanted black bar. On the intro the tile spins in, the bolt strikes with a
flash, Memphis-style confetti bursts out and the name slams down over a neon grid floor; it ends with the place whose
forecast is next and a progress bar to the first page. A smaller copy of the logo sits in the corner of every page.

Pages with nothing to show are skipped: the alert page while all is quiet, the precipitation page when no hour ahead
has a chance of rain of 20% or more (below that the Weather Service does not mention rain), and the local, extended
and hourly pages until their data is in. A page whose data goes away is left at once, even when paused, and joins the
cycle again when its data comes back. Old data is not shown: alerts go 30 minutes after the last good read, the radar
loop after 30 minutes, the towns around after 90, the rest of the report after an hour. When the nearest station has
no fresh reading, the next nearest is tried, up to four; with none, the hourly forecast's current hour stands in and
the page says so. On the remote, Left and Right step through the pages by hand and pause the auto-advance; Up resumes
it. Between pages a quick VHS tracking tear wipes the picture, and if the weather feed goes down the station shows a
1990s colour-bar test pattern.

A ticker along the bottom carries the forecast and the place's alerts. It turns red with a WEATHER ALERT label while
one is out. It says that no alerts are in effect only after a good read; when the alerts cannot be checked it says
that. A jukebox of lo-fi jazz plays underneath — ten songs in shuffle, each lifting into a new key halfway and
fading out before the next, with a short sting at each station ident — and an announcer reads a short summary when
the station comes on, and every hour or half hour if you like. The title of a new song shows for a few seconds under
the clock's left.

On holidays the station dresses up: a garland along the panel, a greeting in the ticker, and fireworks over the sky
cam's town after dark on New Year's Eve, New Year's Day and the Fourth of July. There are lights all December, and
touches for Valentine's Day, St. Patrick's Day, Halloween week and Thanksgiving.

Nothing on screen comes from a stored file:

- **The sky cam** is drawn live by the app: the even crests of the Blue Ridge fading into haze, downtown Roanoke
  with the Wells Fargo Tower and the gables of the Hotel Roanoke, Mill Mountain with its star (lit at night) and a
  broadcast mast with a blinking light, a road and street lamps, pines that lean with the real wind, birds by day and a
  plane at night, all seen through a camcorder with scan lines and a tracking band. Each kind of weather (clear,
  partly cloudy, cloudy, rain, storm, snow, fog) has its own sky, with day, golden-hour and night versions, plus
  occasional touches that match the time and season: the northern lights and a passing meteor on a cold clear night,
  a rainbow over a daytime shower, and leaves tumbling through on a fall day. The sun crosses the sky on its real
  path for the place, from sunrise at the left to sunset at the right, golden while it is low; at night the moon shows
  its real phase. A lake below the road mirrors the sky, glitters under the sun or moon, and freezes in snow. The
  camcorder stamp names the place and shows the temperature.
- **The UV index** and the **pressure trend** are worked out from the data: the UV from the sun's height and the sky
  (an estimate, so the station leans on the LOW/HIGH category word), the trend from the station's last few hours of
  pressure readings.
- **The radar** is the national NEXRAD composite, 12 frames over one, two, three or six hours, centred on the place and
  covering about 280, 550 or 1,100 km top to bottom, with the map redrawn dark, range rings marked in miles, the place's name on a pulsing pin, and a rotating Doppler
  sweep. Frames already read are kept, so a refresh fetches only the new one. The composite covers the lower 48
  states; elsewhere (Alaska, Hawaii, the territories) the page shows the NWS loop of the nearest radar, about an hour.
- **The music** is synthesized on the TV as it plays: soft electric piano, sub bass, lazy drums and a sparse melody,
  through a worn-tape filter with wow, hiss and vinyl crackle. The jukebox holds ten songs, each with its own tempo,
  key, chords and swing: Rainy Window, Night Bus, Sunday Paper, Lantern, Window Seat, Coffee Steam, Porch Light, Late
  Library, Slow Ferry and Snow Day. Each plays for 64 bars, three to four minutes, arranged like a record: an intro of
  keys and bass, the drums, a breakdown to hats alone, a lift into a new key with more melody, and a fade. Every song
  plays once before any comes round again. It was all written for this
  app.
- **The announcer** is the TV's own text-to-speech voice. The music goes quieter while it talks. The alert tone is
  synthesized too.
- **The almanac** is worked out on the TV from the place and the date, with no extra request.

### What to wear

The page leads with the feels-like (the NWS wind chill or heat index, or the temperature when neither applies) and
picks the clothes from six bands:

| Feels like | Headline | Clothes |
|---|---|---|
| 20 °F and below | BUNDLE UP | heavy winter coat; hat, gloves and scarf; warm layers |
| 21–40 °F | COLD: DRESS WARM | winter coat; hat and gloves; long sleeves |
| 41–55 °F | JACKET WEATHER | jacket or heavy sweater; long pants |
| 56–65 °F | LIGHT LAYERS | light jacket or hoodie; long pants or jeans |
| 66–79 °F | T-SHIRT WEATHER | T-shirt; shorts or light pants |
| 80 °F and above | HOT: DRESS LIGHT | light, loose clothes; shorts; a water bottle |

Extras, in green, follow the next 12 hours: waterproof boots for snow, an umbrella or rain jacket for rain now or a
40% chance ahead, a wind-proof layer or windbreaker for wind of 20 mph (or gusts of 25), sunscreen at UV 6 and up,
and "dress in layers" with a line such as TURNING COLDER: DOWN TO 52° BY 9P when the temperature moves 15 °F or more.

In the middle, a bald, bearded man wears the band's outfit: a long coat, beanie, scarf and boots at the cold end,
then a coat, a jacket, a hoodie and jeans, a T-shirt and shorts, and a vest with a water bottle when it is hot. He
holds an umbrella when rain is in the list, wears sunglasses when the sun is, and boots for snow.

The weather acts on him, and his face and body answer it:

- **Cold:** he hunches, hugs himself and shivers, his teeth chatter and his breath shows. When it is freezing he
  stamps his feet and his cheeks go red.
- **Snow:** flakes fall around him, settle on his shoulders, beanie and umbrella, and drift at his feet. He
  catches one in his hand now and then.
- **Wind:** he leans into it, holds his hat on and grits his teeth. His coat hem flaps, his scarf streams, and
  leaves and streaks blow past.
- **Rain:** a grey cloud hangs behind him and a puddle ripples at his feet. Under the umbrella he frowns while
  it shakes and drips; without one his clothes darken and he holds a soggy newspaper over his head.
- **Storm:** lightning flashes and he flinches with an arm up, eyes wide.
- **Fog:** wisps drift past while he squints and shades his eyes to peer through.
- **Heat:** the sun blazes and the air shimmers. He sweats, pants, fans himself and drinks from his bottle.
- **A fine day:** the sun shines behind him; he grins, whistles and waves, or stands with his hands on his hips.

He blinks, bobs and breathes the whole time, so he never stands still. The clothes list beside him is centred in
the space to his right. Under it, NEXT 12 HOURS shows the temperature now and every three hours, each in the colour
of the band it falls in, so a cold evening stands out before you leave.

### How the day planner grades a day

Each day starts at 100 and loses points for each thing wrong with it, each with its own cap:

- **Temperature**, by the high: nothing from 68 to 80 °F; 1.5 a degree below (50 °F loses 27) and 3 a degree above
  (90 °F loses 30), at most 60.
- **Rain or snow**: the rain chance costs 0.65 a percent (30% loses 20, 80% loses 52). Storms cost at least 40, snow
  at least 30.
- **Wind** over 15 mph: 2 a mph (25 mph loses 20), at most 30.
- **Sky**, on a dry day only: fog 10, overcast 8, partly cloudy 2.

| Score | Grade | Typically |
|---|---|---|
| 85–100 | EXCELLENT | mild, dry and calm; a few clouds or a 20% chance at most |
| 70–84 | GOOD | one small drawback: 90 °F, 50 °F, a 30% chance, or 25 mph wind |
| 50–69 | FAIR | one real drawback (a 50% chance, 95 °F, storms possible) or two small ones |
| 0–49 | POOR | rain or storms likely, or a hard cold or hot day |

Under each grade the meter has ticks at 50, 70 and 85, and the line beneath names what cost the most points. A key
along the bottom of the page gives the four bands.

The weather is read every 10 minutes, the radar every 5, the towns around every 20 and the alerts every minute. The alerts are those for the place itself, plus any
alert in the state that names its city. Against burn-in, the picture drifts a few pixels now and then.

Package `com.gathin.weatherstation`. It runs on its own on any Android TV or Google TV. On the cleanyourtv
launcher's Home it is also a module card, **Weather Station**: OK opens
it full screen.

![Current conditions beside the sky cam, with December's lights on the panel](screenshot.jpg)

*A preview drawn on a computer by the app's own code, with made-up weather.*

The NWS covers the United States and its territories only. Anywhere else the station shows "WEATHER DATA
TEMPORARILY UNAVAILABLE".

## Weather alerts

Alerts are read every minute, on their own, so a failed forecast does not hold them up. They are sorted by danger. A
new warning breaks in: the alert page comes up at once for 40 seconds, a tone plays, and the announcer reads what is
happening and what to do. Each alert breaks in once, not again for its updates. What breaks in, the tone, the voice and
quiet hours are all settings, and **Try a test alert** plays a made-up one. During quiet hours only act-now warnings
(such as tornado and flash flood) break in, unless you turn that off too.

The tone is the station's own three bells, on purpose unlike the tones of real emergency broadcasts. **Do not rely on
this app for your safety**: it needs the internet and only works while it is on screen. Keep phone alerts or a weather
radio as well.

## Install

Download `MJs-Weather-Station.apk` from the
[Releases page](https://github.com/mjvstheapps/MJs-Weather-Station/releases) and install it over ADB, with your TV's
own address in place of `192.168.1.50`:

```sh
adb connect 192.168.1.50:5555
adb -s 192.168.1.50:5555 install -r MJs-Weather-Station.apk
```

## Build it yourself

You need JDK 17 and Android SDK 34.

```sh
git clone https://github.com/mjvstheapps/MJs-Weather-Station.git
cd MJs-Weather-Station
./gradlew --no-daemon assembleRelease
```

On Windows, run `gradlew.bat` instead of `./gradlew`. The APK is written to
`app/build/outputs/apk/release/app-release.apk`. It is signed with your computer's debug key, so an APK built on a
different computer will not install over this one without uninstalling first.

GitHub also builds the app on every push to `main`. When `versionName` in `app/build.gradle` is new, it publishes the
APK as a release.

## Make it the screensaver

```sh
adb -s 192.168.1.50:5555 shell settings put secure screensaver_components com.gathin.weatherstation/.StationDream
adb -s 192.168.1.50:5555 shell settings put secure screensaver_enabled 1
adb -s 192.168.1.50:5555 shell settings put system screen_off_timeout 1200000
```

The last line starts the screensaver after 20 minutes without a key press; the number is milliseconds. If you
use the cleanyourtv launcher and your theme sets `home_idle_clock_minutes`, the launcher's own clock comes on first
from Home. Set it to 0 to get the station instead.

As a screensaver the station takes no keys: any key wakes the TV. Settings changed in the app apply to it too.

To see the screensaver at once, run `adb shell am start -n com.android.systemui/.Somnambulator`.

## Settings

Open the station from its card or the app row, then press OK or Menu. The station shrinks to one side and keeps
running while the settings slide in beside it, so every change shows at once. Up and Down move, Left and Right change a
value, OK does what the row says, and Back goes back. Closing returns to the page you were on.

![The settings panel beside the running station](settings.jpg)

| Section | What is in it |
|---|---|
| Location | Find a town by ZIP code or name, find it automatically, and up to six saved places |
| Sound | Music and its volume, skip a song, the announcer (off, at start, every hour, every 30 minutes), read it now, and each of the ten songs on or off |
| Display | Theme (Classic Blue, Midnight, Sunset, Teal), old TV look, US or metric units, 12- or 24-hour clock, holiday touches, song titles |
| Radar | Loop of 1, 2, 3 or 6 hours (frames 5, 10, 15 or 30 minutes apart); range Local (about 280 km), Regional (550 km) or Wide (1,100 km), lower 48 states only |
| Pages | Pace (slow, normal, fast), and each page on or off. Weather alerts always show |
| Alerts | What breaks in (none, warnings, watches too, all), the tone, reading aloud, quiet hours, whether danger breaks through them, and a test alert |
| About | The version, when the weather, radar and alerts were last read, the drawing speed, and a reset |

The Weather Service's own forecast wording stays in °F and mph with metric units.

The theme recolours the background, panel and crawl. The logo, the intro, the grape title bars and the accents taken
from the logo (apricot and sky cyan) stay the same across all four.
The place is found from the TV's internet address, so a VPN can move it. The place, theme, units, CRT tube and radar
can also be set over ADB, which then opens the station with its settings:

```sh
adb shell am start -n com.gathin.weatherstation/.SettingsActivity --es latlon "37.27,-79.94" --es theme teal --es units metric --es crt on
adb shell am start -n com.gathin.weatherstation/.SettingsActivity --es radar 3 --es range wide
```

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | To read the weather and the radar while the station is on screen. |

That is all. Nothing runs in the background, and there is no account, telemetry or ads. These are the only
requests the app makes:

- **`api.weather.gov`:** the forecast, the hourly forecast, the latest observation and the last few hours of
  observations (for the pressure trend), the latest observation of up to ten stations around, the active alerts for the place, and the active alerts for its state (only
  those naming the city are shown).
- **`mesonet.agron.iastate.edu`:** the Iowa Environmental Mesonet at Iowa State University, for the radar: the time
  of the newest national composite, and one map image per frame not already read.
- **`radar.weather.gov`:** the radar loop of the nearest NWS radar, only outside the lower 48 states or when the
  Mesonet does not answer.
- **`ipwho.is`:** once per start, to find the place. This is skipped when you set a place.
- **`geocoding-api.open-meteo.com`:** only when you search for a place in the settings: the ZIP code or name you typed.

Each server sees the TV's internet address, as with any visit. The user agent is
`MJsWeatherStation/1.1 (Android TV; github.com/mjvstheapps/MJs-Weather-Station)`. The settings stay in the app's own storage.

## Tested on

Version 1.0 on an onn. Streaming Device 4K pro, Google TV 12. (Version 1.1 has been tested on a computer only: the unit
tests, and the whole station run against made-up weather.) Tested on the TV:

- installed with `adb install`, then set as the screensaver and started;
- every page checked against live NWS data, including the precipitation chart, the radar loop and its time-line, and
  the UV and pressure-trend read-outs;
- all four themes and both unit systems, from the settings screen and over ADB;
- the new sky-cam scenes (aurora, meteor, rainbow, autumn leaves) and the station ident with its musical sting;
- the day planner, D-pad page browsing (Left/Right/Up), the SMPTE test-pattern error screen and the CRT tube mode;
- the music and the announcer.

The NWS parsing and the unit and UV helpers have JVM unit tests (`./gradlew testReleaseUnitTest`).

## Credits

MJ's Weather Station began as an add-on for cleanyourtv, which is under the MIT License. See [LICENSE](LICENSE).
