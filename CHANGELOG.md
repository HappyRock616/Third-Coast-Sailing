# Changelog

## 0.10.2 (unreleased)

### Added
- **Backup and restore** (menu → Backup): one file in Download/ThirdCoastSailing with your boats and custom polars (also as .pol files), the trip track (also as a GPX file for other apps), the route, the barograph log, the Celestial workbooks and the app's settings. Restore from a backup… shows what the file holds, asks, replaces, and restarts the app. An active anchor watch or MOB, the paired watch and downloaded weather are left out; a restore waits until the anchor watch and MOB are off.
- **Save charts to Downloads** (Charts screen): copies the installed regions to Download/ThirdCoastSailing, so they survive an uninstall; Import from a folder… brings them back.
- Uninstalling now offers to keep the app's data (for reinstalling the same copy).

### Changed
- Track points are saved with their GPS time (for the GPX file).

### Fixed
- Charts → Import from a folder… now accepts regions downloaded by the app (chart files named with their build date, such as ontario_20261119_0159_chart.pmtiles); before, they were installed under the wrong name and reported as not matching the chart list.

## 0.10.1 (2026-11-23)

### Added
- **Garmin watch link (optional, in development):** the phone side of the Third Coast Sailing watch app. The watch shows the gauge, forecast wind and waves, depth, route, anchor watch and MOB, and can set the anchor or raise a MOB from the wrist. It goes through Gadgetbridge (Garmin Connect is detected but not yet confirmed to work); the watch app's requests reach TCS through a small server that only accepts connections from the phone itself. Pair from the watch box under Boat in the menu: a setup checklist walks through Gadgetbridge, its Intent API switch and picking your watch ("Nearby devices" permission, used only to read which paired Bluetooth device is the watch). Pairing is confirmed on the phone with Allow and checked on every message. The watch app itself is not in the Connect IQ store yet.
- A MOB raised from the watch keeps the time it was tapped, even if it arrives late; the pin uses the watch's GPS at that moment, else the phone's position then, else the phone's position on arrival, flagged on screen.
- **Celestial modes:** Training · Show me, Training · Check me, and Navigator (dead-reckoning based, GPS hidden until Compare); bearing at MARK, noon Sun and Polaris latitude lessons, orange variables in every equation, and a fix workbook.

### Changed
- Gauge speed and course blank out below about 0.5 kt (course below about 1 kt, or when the GPS says its course is unreliable) instead of jumping around at the dock; the course ring stays at the last good heading, dimmed.
## 0.10.0 (2026-11-19)

Needs the new chart packages: the five lake packages now carry the currents grid, and all 23 regions were re-tiled. Publish them (catalog re-signed) together with this version, or the Currents switch reports "update your lake charts".

### Added
- **US coast:** charts for 18 coastal regions, Maine to Texas, the West Coast and Hawaii, alongside the five Great Lakes. Coastal NWS wind and gust forecasts, NOAA GFS-Wave wave forecasts on open coast, and coastal marinas and anchorages from OpenStreetMap. Coastal depths are charted below MLLW; the tide is not added.
- **Built-in outline map** of North America (land in the chart colour, state, province and country lines and names), so the chart never shows an empty screen. Hold the center button to see all installed charts; Charts → Show jumps to one.
- **Great Lakes surface currents** from NOAA GLERL (GLCFS): small animated arrows that follow the flow, coloured on a 0–1+ kt scale. Menu switch; refreshed every 4 hours or on demand. The model grid ships inside the lake packages.
- **Heading line** with dots at 15 min, 30 min and 1 h, and with Currents on a **current-predictor line** showing where the boat goes with the current added along the way.
- **Route times:** each pin shows the time to reach it (from the boat's polar and the forecast wind), the next leg's course, and an orange barb with the forecast wind on arrival. The route box shows the planned time when the boat isn't moving.
- **Forecast slider with play:** starts at the last update; its box shows the forecast time on screen and follows the clock until you drag it or press play.
- **Legends in the menu:** each weather switch that is on shows a one-line legend under it (wind/gust scale, barb key, wave crests and model run, currents scale with update time).
- Water shallower than the boat's minimum depth is **hatched red**, drawn above the wind colour.
- After a reboot or app update with the anchor watch on, a loud "Anchor watch STOPPED" notification (it can't restart by itself).

### Changed
- Anchor watch keeps running when the app is swiped away (stop it in the app or with the notification's ⚓ Stop Anchor Watch button); it needs precise location and a fresh fix, and resumes after Android restarts it. The "watch stopped" warning uses the alarm sound, so it is heard in silent mode.
- MOB needs a fresh fix (or places the pin on the first fresh one, "Waiting for GPS fix…"), and hides the route and weather layers instead of deleting them.
- The trip track survives restarts, and background fixes are saved as they arrive.
- Weather marks (barbs, crests, current arrows) are kept off land using a snapshot of the map.
- Location is asked for after the first-run disclaimer; once denied for good, the Allow buttons open the app's settings page.
- Route box and menu are more compact; the COG/SOG box and the "Weather updated" message are gone (the gauge and the forecast strip show them).
- Lights with no charted period flash with a typical period and say "period not charted".
- Back closes the menu; the menu reopens where it was scrolled.

### Fixed
- An app freeze (ANR) from checking land for every weather mark with full map queries.
- Re-dropping the anchor while the alarm rang could leave the bell ringing with no way to silence it.
- Route calculation blamed the wind when a pin was on land; it now says the pin is on land or too shallow.
- Courses could show as 360°M; VMG could show -0.0.
- A damaged boats.json no longer crashes the Boat screen; a damaged barograph line no longer shows a false storm warning.
- Lake wave downloads are checked to be forecast files before replacing the old one.
- Celestial: a shot uses the GPS position at MARK TIME, not when Enter is pressed.
- Chart import shows the real error, waits for a download of the same region, and says when a package has no routing data.
- Gusts and wind legends, "Landmark" in the chart key, and other small layout fixes.

## 0.9.0 (2026-11-04)

Includes 0.8.2 and 0.8.3, which were not released on their own. Needs the signed chart list: upload the new `catalog.json` and `catalog.json.sig` to the charts release before publishing (see 0.8.2).

### Changed
- **Runs on Android 10 and newer** (was Android 14). Vibration, the GPS satellite callback and the barograph's background service use the older Android calls where needed.
- **Anchor alarm ignores single GPS glitches**: a fix outside the circle only within its own GPS error is checked again at once with fresh fixes (up to 30 s; no fresh fix means alarm). A clear move outside still sounds the bell immediately.
- The app version is set in one place (build.gradle.kts) and shown from there; downloads identify the app with its real version.
- Libraries updated: Android Gradle Plugin 9.5.0, Gradle 9.8.0, Kotlin 2.4.21, Compose BOM 2026.09.00, core-ktx 1.19.1, lifecycle 2.11.0, activity-compose 1.13.0, documentfile 1.1.0. MapLibre stays at 12.1.3.

### Fixed
- The almanac search (and looking a body up by name) could crash: the list of bodies was built before the Sun and Moon existed.

### Security
- Forecast files with impossible grid or value counts are skipped instead of decoded (no huge memory allocations from a damaged file).
- A marina's Website button only opens http:// or https:// links.

## 0.8.3 (2026-10-29)

### Changed
- **Release builds are optimized with R8 again** (whole app, full mode): a much smaller app with faster installs and updates. Google Play requires this for apps with more than 10 MB of code from February 2027 (this app had about 25 MB). Keep rules are in `src/main/keepRules/rules.keep`; the sextant guide pictures, loaded by name, are kept in `res/raw/keep.xml`.
- Code comments: every class, function and constant now has a short description (KDoc / Javadoc), and every source file a header saying what it does.

## 0.8.2 (2026-10-29)

Needs the signed chart list: upload `catalog.json` and `catalog.json.sig` to the charts release before publishing this version.

### Security
- **Signed chart list**: the chart catalog must carry a valid signature (`catalog.json.sig`, ECDSA P-256) made with the project's private key, which never goes on GitHub. The app checks it on download and again when it reads its saved copy, so altered charts are refused even if the release files were changed.
- **Strict checks on the chart list**: lake ids, file names and download links must be plain names on this project's charts release, so nothing in the list can point outside the app's chart folders.
- **Imported chart folders are checked** against the signed chart list. Charts that don't match (self-built, another build, or altered) are only installed after an "Unverified charts" question.
- **Size limits on downloads**: the chart list, unpacked chart files (also checked against their unpacked checksum), forecast files, NOAA directory listings and the buoy file, so a misbehaving server can't fill the phone's memory or storage.
- **Buoy station ids** from the chart files must be plain NOAA ids before they are used in a file name or link.

### Fixed
- Tapping Call on a marina no longer crashes on devices without a phone app (some tablets).

### Added
- **Great Lakes only, clearly**: the chart stays on the Great Lakes (it can't be panned or zoomed away from them). When the phone is outside the region, the chart shows Michigan with a large Third Coast logo over the Lower Peninsula instead of a boat on an empty map, and the center-on-boat button and boat marker are hidden.
- **Privacy policy** link on the About screen (also on the store listing).

### Changed
- Outside the region, features that depend on the charts or forecasts at the boat are greyed out: the Track switch, snapping a route start to the boat (with VMG and ETA), the crash warning on the current heading, the gauge's wind, polar target and depth, and the barograph's nearest-buoy comparison. Course, speed and heading on the gauge stay live, and routes can still be planned on the lakes.
- MOB and the anchor alarm keep working anywhere. While either is on outside the region, the chart may leave the lakes and centers on the boat.
- Where there is no chart, the background is now plain grey instead of land color, so the app never suggests land or water it hasn't charted. Lakes not downloaded and some areas beyond the chart edges show grey too.

## 0.8.1 (2026-10-27)

### Changed
- **Barograph menu button** matches the Anchor button: same size, the full name "Barograph", and a new icon (a small analog barograph: chart drum with a red pressure trace, pen arm, aneroid stack). The pressure reading is no longer shown on the button; it's on the Barograph page.
- **Menu rows fit the narrow menu**: Barograph and Anchor share one layout (button, hold-to-reset arrow, switch) with a slimmer arrow and padding so the full names fit; the chart key's bottom row spreads its six symbols evenly so "Landmark" is no longer cut off.

## 0.8.0 (2026-10-22)

Needs the 1.4 charts (download them again from the menu → Charts). With older charts the app works as before, without the new marks.

### Added
- **Lights, buoys, beacons, landmarks and names on the chart**, from the NOAA charts. What shows depends on the zoom, most important first:
  - **Zoom 9 and out**: town names; major lights (seen 10 nm or more) as flares.
  - **Zoom 10–11**: harbor entrance lights (5 nm or more); the major light's pattern ("Al Fl W R 10s"); conspicuous landmarks (TOWER, R TOWER, STACK, TANK); NOAA course lines with their bearing; lake and bay names.
  - **Zoom 12**: every light with its pattern; red and green buoys and beacons; Coast Guard stations; park names; lighthouse names.
  - **Zoom 13**: buoy and beacon numbers.
  - **Zoom 14 and in**: full light text with height and range ("Fl G 6s 27ft 6M"); fog signals ("HORN (MRASS)"); flagpoles and minor landmarks.
  - Labels that would overlap are left out, keeping the most important.
- **Symbols**: a flare in the light's color (white drawn yellow, two-color lights split), bigger with a tower ring for lighthouses; red triangles and green squares for buoys, the same on a short post for beacons; yellow or white diamonds for special and safe-water marks; a ring with a dot for landmarks; magenta arcs for fog signals; a navy CG badge. None of them is round, so they never look like the weather-buoy or hazard dots.
- **Tap any of them for a card**: name, type, the pattern with a lamp that blinks it, the pattern in plain words ("White and red, alternating, every 5 s"), height and range, the fog signal, a yellow ⚠ note such as "Not visible westward", and a strip that plays the flash timing.
- **Animated lights**: from zoom 13, after sunset (or any time in night mode), each light flashes in its own color and pattern, using NOAA's timing where the chart has it. Flashes shorter than 0.3 s are stretched so they can be seen; the period is exact. Not in step with the real lights.
- **Chart key**: the bottom row is now Marina, Track, Fix, Light, Aid, Landmark.

### Changed
- Chart labels use Roboto, the app's own font, bundled so they work offline.

## 0.7.6 (not released on its own; included in 0.8.0)

### Added
- **Barograph.** Menu → *Baro* (below Waves): the button opens the Barograph page, the switch turns logging on and off, the hold arrow resets the log (like the trip log). The button shows the pressure and the 3-hour change in the tendency color. Grayed out on phones without a barometer (the page then says so).
  - **Logging**: a 2-second burst of readings (median kept) every 5 minutes, every minute while the weather is turning (falling faster than 0.5 hPa an hour, or a jump over 1 hPa) and for an hour after; the sensor is off between bursts. Works with the screen off (a small notification, like the trip track); stops when the app is closed. Opening the page takes one fresh reading. Readings are kept 14 days.
  - **Filtering**: a reading that jumps away and snaps straight back (a slammed hatch, a gust) is dropped; a jump that holds is kept and checked as a squall. Trends are straight-line fits over the last hour and the last 3 hours.
  - **Page**: sea-level pressure in hPa (corrected for the lake's height, same units as the NOAA buoys), TREND in Met Office terms and an OUTLOOK symbol (⛈️ 🌧️ 🌥️ ⛅ 🌤️ 💨, from pressure only), a tendency color bar (−8 to +8 hPa / 3 h) with a pointer, and the graph: colored band under the line by tendency, the 3-hour trend continued (dashed orange), the nearest NOAA buoy's pressure as dots, ▼ where an alert level was reached, outlook symbols along the top. Drag sideways or use the ‹ › tabs to scroll; slider for 3 h / 6 h / 24 h / 3 d (default 6 h).
  - **Warning**: a yellow box over the chart (⚠️, trend, outlook, color bar) when the fall turns serious: −1.2 hPa an hour or −3.6 in 3 h held 10 minutes; −2.0 an hour or −6.0 in 3 h held 5 minutes; or a squall jump (1.5 hPa within minutes, still up 2 minutes later). Tap it for the Barograph, tap anywhere else to clear it. It comes back only if it gets worse, and can warn again only after 2 hours of steady or rising pressure.
- **Sunrise, sunset and moon phase** in the menu's GPS box, on the right of the satellites line: today's sunrise (▲) and sunset (▼) for the boat's position (the chart's center until there is a fix), in the phone's 12- or 24-hour format, and the moon drawn in its current phase. Worked out once a day.

### Fixed
- **A route start snapped to the boat came unhooked** when the screen went off or the app was closed and reopened. The link, and which pins have been reached, are now kept.

### Changed
- **North is always up**: two-finger rotate and tilt are off on the chart (the screen still turns to landscape).
- **Gauge touch area is a circle** over the compass ring, so its transparent corners no longer block the chart or the menu button.

## 0.7.5

### Changed
- **Routes start where you put them.** The route no longer always starts at the boat, so you can plan and measure anywhere ("what if" passages far from where you are).
  - **+** drops the next pin in the middle of the current view. The first pin is the start (green push pin), the ones after it are waypoints (black, numbered) and the last is the finish (checkered flag).
  - Let go of the start pin within about a fingertip of the boat and it snaps onto the boat and follows it as you move; hold and drag it to unhook it again. The link isn't saved: after a restart the start is a plain pin.
  - Snapped to the boat, the route box shows distance, VMG, time and ETA as before. Not snapped, it shows the distance and, once calculated, how long the route takes.
  - **Weather routing** starts at the start pin at the forecast time on the slider (now when the slider is at now), as if the boat were there then. The route still has to fit inside the forecast.
  - The **crash warning** on the route checks only the route itself, from the start pin on, not the boat's way to it.
  - Hold **−** for 1.2 seconds to clear the whole route (a ring fills while you hold); a tap still removes the last pin.
  - **Calculated routes are labeled leg by leg**: the teal line is split at each tack or gybe (course change over 10°), each leg labeled with its distance and magnetic course to steer, with a small marker at each turn.
  - **Sailing a route** (start on the boat, planned or calculated): the route box shows **STEER** (magnetic course) and **NEXT** (distance) to the next point; a point counts as reached within 0.1 nm and the next one takes over. No sound.
  - **Re-route from the boat** by hand: clear the calculated route and calculate again; it starts from the boat now and goes through the pins not yet reached.

### Fixed
- **Weather routing found no water away from the shore, and the crash warning never found a depth.** Android's built-in SQLite has no R*Tree, so the routing file's spatial index returned nothing on the phone; features are now found by bounding boxes read from the geometry headers. Large depth polygons are read in one piece through a file descriptor. A route that still can't be found says why (no wind, start on land, or how many headings are blocked, with what the water grid loaded).

## 0.7.4

### Fixed
- **Star finder showed no stars on some phones.** The sky was rebuilt for every GPS fix, and on a phone with steady fixes each rebuild was cancelled by the next, so the stars, constellations and names never appeared (the sky stayed at its dark fallback). The finder now takes the position once when it opens and draws the sky once per opening; the rest of the app keeps its live GPS. This also stops the compass smoothing from restarting with every fix.

## 0.7.3

### Added
- **Crash warning.** A red cartoon line drawing of a sailboat snapped in two and sinking into the waves marks the first water shallower than your minimum depth (the water shaded red) that you would hit. On the current heading it looks 30 minutes ahead at your speed (0.5–5 nm), over a narrow ±5° cone in front of the boat using the course averaged over 30 seconds, and only when moving over 1 kn, checked every 20 seconds to save power; the mark is placed straight ahead on the course line. On a plotted route it marks the first shallow spot along the legs. It stops at the first obstruction; no label, no sound.
- **MOB (man overboard).** In the menu just above the GPS box: a soft-red box with a thick red border, the same height as the Boat button. One tap marks the boat's GPS position with a red push pin and clears the chart (wind / gust color, barbs, waves, the route and any weather routing go off; the wind gauge stays as it was). A red line runs from the boat to the pin, labeled true bearing and distance, and the same MOB box sits across the top of the chart: a timer counting up the time in the water (to the second), bearing and distance. An orange drift triangle opens downwind from the pin and grows with time: length = 0.96 % of the forecast wind × time, spread ±0.54 % of the wind × time (US Coast Guard person-in-water leeway, "PIW, unknown state": Allen & Plourde 1999, CG-D-08-99; Allen 2005; see the README for the working and its limits; no current included). Reset by holding the MOB box (menu or chart) for 5 seconds; a darker shade fills across it as you hold. The mark is kept on the phone until reset.
- **Anchor watch.** Menu → *Anchor* (with an on/off switch beside it, and a hold-to-reset arrow while an anchor is saved). Switching on drops the anchor at the boat's GPS position (0 ft: mark it from the bow as the anchor goes down); the Anchor screen can instead place it ahead: point the top of the phone at the anchor, type the distance, *Set ahead* (uses the compass, true bearing). The chart shows the anchor, a bold red circle at the alarm radius (default 100 ft, ±25 ft or typed) and a dashed line of the boat's swing (one GPS fix every 2 minutes). A large yellow box at the top shows distance and true bearing to the anchor, or "GPS fix lost". Outside the circle, or no GPS fix for 10 minutes, the *Third Coast Ships Bell* (made in code) sounds on the alarm channel, which plays even on silent or Do Not Disturb, and the phone vibrates; the box gets a red border and reads **Alarm Silence**. Either volume button (with the app on screen), tapping the box, or *Silence 15 min* on the notification silences it for 15 minutes, then it re-arms. Runs all night with the screen off; closing the app stops the watch. The anchor point and radius are kept on the phone, so after a flat battery and a restart the anchor is still marked: switch the watch back on to resume.
- **Compact menu.** Narrower, with the logo and THIRD COAST / SAILING at the top. Every switch is an icon and one word (Track, Wind, Gusts, Barbs, Waves, Night, Gauge, Offline) with no descriptions. Boat, Celestial (with a small sextant), Charts and About are large orange-bordered buttons with icons at the bottom. Charts (lake downloads and updates, with the yellow not-for-navigation banner) opens its own screen.
- **Chart key** in the menu: buoy fill = wind (0, 8, 14, 20, 25+ kt; gray = no report for 2 h), buoy ring = waves (<3, 3–5, 5+ ft), and the marina, shallow-water, track, route and celestial-fix marks.

### Changed
- **Marina symbol.** Marinas are now an orange rounded tile with an anchor instead of an orange dot, so they never look like buoys.
- **Trip track reset.** Hold the reset arrow (↺) for 1.2 seconds to clear the track (an orange ring fills while you hold; let go early to cancel). A tap no longer clears it.
- **GPS only.** The app no longer uses network (cell / Wi-Fi) location at all.
- **Wave crests drift at every zoom** (they used to stop moving when zoomed out past about one lake). Same battery use: the number of crests depends on screen spacing, not zoom.

### Fixed
- Trip track zigzags and starbursts. Rough network positions, which were mixed in every 5 seconds, are gone (GPS only). The track also leaves out impossible jumps (a fix that would need far more than twice the GPS speed to reach); after three in a row the new position is accepted, so a real move after a GPS gap still shows. Each track point is the moving average of the last 3 GPS fixes. The boat and navigation still use every GPS fix.
- Wind / gust color showed as blocks over land when zoomed out or panned away from the downloaded lakes. The color is now drawn only where the Great Lakes wave model has water, so it stays on the lakes at every zoom.
- Star finder: the 3D boat never appeared. The Android build stores the gzipped boat model unpacked under a shorter name, so the app couldn't find it; it now loads either form.
- Star finder: every star, the constellation lines and the names are now shown day or night (they were hidden in daylight and faded in at twilight), as a learning aid. Navigation stars, planets and the Moon have floating name labels. Below the horizon is now plain solid ground.
- Star finder: the orange arrow now works at every level and points to the body the finder was opened for (or one you tap). Off screen it shows the way to turn, worked out from bearing and altitude so it no longer flips when the body is behind you, with a label giving its name, bearing and altitude, or "below the horizon now".

## 0.7.2

### Added
- **Trip track.** A *Trip track* switch in the GPS section of the menu records a thin dashed line of where the boat has been, labeled with distance and elapsed time (e.g. "12.4 nm · 1:23", updated every minute). Switching it off stops recording and the clock but keeps the line; switching it back on continues it. The line is continuous: any gap (switched off, phone asleep) is spanned by a straight line and its distance counts, while time spent switched off doesn't. Once there's a track, a reset arrow (↺) appears beside the switch to clear it. Nothing is saved between app sessions. Points are recorded every 15 m (50 m when nearly stopped, so drifting at the dock adds nothing). While Trip track is on and the app is in the background or the screen is off, the position is still sampled every 5 minutes; Android shows a "Trip track recording" notification during that time. GPS isn't used in the background at any other time, and swiping the app away stops it.
- **Celestial navigation trainer.** Menu → *Celestial navigation trainer*. A yellow "Training · not for navigation" banner sits at the top. Pick a skill level (Beginner, Intermediate, Advanced); it applies to all three tabs:
  - **Plan:** today's dawn, sunrise, noon, sunset and dusk times. Beginner and Intermediate also get what to shoot and when, with preset altitude and bearing, plus *Find in sky* and *Add to workbook* buttons. Beginner adds tips and *How to take this sight ›*, which opens the sextant guide. Advanced gets the times only.
  - **Workbook:** one card per sight. The next shot's entry is always showing, headed "Shot 3" (and so on): tap **MARK TIME · SHOT 3** the instant the body touches the horizon and it writes the time, to the second, into the time box; then type the sextant reading in the angle box and tap *Enter ✓*. Either box can be typed by hand (a time from your watch, or a correction). Take 3–5 shots: they're averaged, and any off the trend are struck through with one sentence saying why (for example "5.2′ higher than the line through your other shots, likely a misread drum or the body held above the horizon, so it isn't used."). The working is laid out line by line the way a navigator writes it, each line with its equation:
    - almanac values at the hour, plus the minutes-and-seconds increment and the small v/d corrections;
    - index correction, dip, refraction, parallax and semi-diameter, giving the observed altitude;
    - assumed position, LHA, calculated altitude and azimuth;
    - intercept (miles toward or away).
    
    Levels:
    - **Beginner:** filled in, with a *From the almanac* drop-down showing the table rows the numbers came from.
    - **Intermediate:** filled in, with those rows always shown.
    - **Advanced:** you type every line from the Almanac tab. A wrong line is struck through and outlined red, with no explanation and no correction; the line of position and fix are plotted from your own numbers.
    
    At Beginner and Intermediate, *Open the page ›* and the › beside each almanac line open the almanac at the page and row that number came from.
    
    Height of eye defaults to 9 ft (standing on deck). Beginner picks from a drop-down (sitting in the cockpit 6 ft, standing on deck 9 ft, standing on the cabin top 11 ft); the other levels type any height. There's also a box for index error. With no GPS, type a DR position. Sights are kept between app sessions.
  - **Almanac:** a book, laid out like the printed almanac (paper-colored pages, serif type, hours in groups of six, yellow increments pages), one UT day per page: Sun & Moon, Aries & planets, Stars, Increments, Dip & refraction. ◀ ▶ turn the day; pinch to change the type size. *Search* jumps to a body ("rasal"), a date ("Oct 18"), a UT time ("23:46"), an increments page ("46m") or "dip 9", and also lists your own sights of a body.
  - **Sextant guide:** one step per screen with a big picture and large text, for the body you're shooting (Sun, Moon, star or planet). Swipe or use Back / Next; the dots and *Steps ▾* jump straight to any step. The step you were on is remembered for 15 minutes (until the app is closed), so you can switch to the workbook and come back to it. *Read the sextant* has a second picture, a close-up of the micrometer drum and vernier with the reading written underneath (22 . 4′). Times are marked in the workbook, like on paper. Opened from *How to take this sight* on the Plan tab or *Guide* on a sight.
  - **On the chart:** lines of position and the fix are drawn in purple, labeled with the body and time. Tap a fix to open the workbook.
  - **How good is the fix?** At the bottom of the workbook: the error compared with GPS (distance and true bearing from the GPS position; against the typed DR when there was no GPS), and a circle the true position should be inside about 95% of the time, also drawn round each fix on the main chart. The circle comes from how each sight was rated and how many shots it had, and from how widely the lines cross; if the lines disagree more than their ratings suggest, it's enlarged and the workbook says so. Each sight (Intermediate and Advanced) has a *Conditions* drop-down, defaulting to Moderate: **Easy** (calm, steady deck, sharp horizon), **Moderate** (some motion, fair horizon), **Hard** (rolling hard, rain or spray, hazy or dim horizon, or the body under 15°). Harder sights count for less in the fix. At Beginner level every sight is Moderate. The sextant guide has a new last step, *Rate the conditions*. All bearings in the trainer are true (°T).
  - **Plotting aids.** Each sight's reduction ends with a small plot, drawn north-up like a plotting sheet: the assumed position (AP), a dashed line toward the body at its true bearing (Zn) with an arrowhead and ★, the intercept in orange, the line of position at right angles, and the boat at its GPS / DR position on its course. Beside it: "Line of position · Zn 231.9°T · 7.1 nm away from Rasalhague" and a color key. Tap it for a large labeled plot (with a scale) and the four plotting steps worked for that sight. The fix card has a plot of the fix: every line, an arrow from the fix toward each body with its bearing, the 95% circle, the GPS (or DR) position as a square, and the boat on its course. The boat is only for orientation: its heading never changes a line. The sextant guide gets three plotting steps with pictures: *Where you looked*, *Plot the line* and *Cross the lines for a fix*.
  - **Fix log for the trip:** *Save fix ✓* on the fix card keeps the fix and its workbook and starts a fresh workbook for the next one. Saved fixes stay on the chart, joined by a dashed purple line with each leg labeled true bearing and distance ("084°T · 8.4 nm"). The *Workbook ▾* drop-down at the top lists *Current* and each saved fix by its time, and opens saved workbooks read-only. Everything is kept on the phone through app restarts for the length of a trip (not exported). The reset arrow (↺) appears once anything is entered and, after a confirmation, clears the current sights, every saved fix and the fix log.
- **3D star finder** (*★ Sky* in the trainer, *★ Find* on a sight, or *Find in sky* on a suggestion). Hold the phone up and the sky turns with it, using the phone's compass with magnetic variation applied. It's for a rough look only, not for measuring.
  - **Sky:** shaded for the real time, date and place, without the camera. It runs from blue day through an orange glow on the horizon under the Sun at twilight (with the pink band opposite the Sun just after sunset), to dark night. Stars come out as it darkens. Constellation figures are drawn, with names, and so are the navigation stars, planets and Moon.
  - **Boat:** a 3D model with the round logo and "Third Coast" on both sides and its navigation lights on. It lies on its last course inside a compass ring fixed to north, seen from behind in the direction you face. A vertical line runs from the boat up to a box showing where the phone points (bearing and altitude).
  - **Using it:**
    - Beginner: an orange arrow points to the suggested star.
    - Any level: tap a star, planet or the Moon to select it, then *Use* or *Add sight*.
    - Pinch to zoom; on devices with no compass, drag to look around.
    - ✕ or Back returns to the workbook.
- **Celestial navigation trainer: calculations.** Built-in almanac for the Sun, Moon, Venus, Mars, Jupiter, Saturn and the 58 navigational stars (checked against JPL's DE421 ephemeris: within 0.3 arc-minutes); full sight reduction from sextant reading to line of position (index error, dip, dip short of a shoreline, refraction with temperature and pressure, parallax, semi-diameter); fixes from two or more sights, including running fixes for a moving boat; daily sight planning following Bowditch (twilight star windows, the best three stars about 120° apart with preset altitude and bearing, shooting order, morning / noon / afternoon Sun, Sun–Moon daytime fixes); star finder data with constellation figures and names; printed-almanac style tables for working by hand; three skill levels (beginner step-by-step, intermediate suggestions, advanced tables only); and eight sextant step pictures.
- **About & credits** (bottom of the menu): version, the not-for-navigation statement, the name ("Third Coast" is a common name for the Great Lakes; no affiliation with any business or organization), free and open source (AGPL-3.0, link to the code), and every data source and library with its terms, including the OpenStreetMap attribution. The README has the same name note.
- **First-launch notice.** Before anything else, a one-time "Before you start" notice says the app is for reference only, not for navigation, and must be accepted ("I understand").
- **Workbook: air temperature (°F) and pressure (inHg)** for the refraction correction (Intermediate and Advanced; defaults 50 °F, 29.83 inHg).

### Changed
- **Adding and moving route points.** "+" now drops the next point straight away, a quarter of the screen height ahead (so the spacing follows the zoom): the first point goes along the boat's course (straight up the screen when stopped or without GPS), later points continue the last leg. To move a point, hold it for about half a second without moving (the phone buzzes), then drag; quick taps, swipes, pans and pinches never move a point. Routes are limited to 6 points (the "+" fades at the limit).
- **Minimum depth per boat.** Boat setup has a new *Minimum depth* dropdown (6, 12, 18, 24 or 30 ft; default 24 ft). The weather router and the chart shading both use the active boat's setting.
- **Shallow water is shaded red, with one red line at the limit.** Water shallower than the minimum depth gets a light red fill instead of red outlines around every shallow area. This removes the confusing extra lines at chart seams, dredged channels and band edges. A single red line marks the charted contour at the minimum depth (from zoom 8 inward).
- **Disclaimer banner.** A yellow "Not for navigation · Reference use only" banner sits at the top of the Charts section of the menu.
- **Selection ring.** A blue ring marks the marina or buoy whose info card is open.
- **Lower battery use with waves on.** The wave-crest animation updates about 10 times a second instead of every screen frame (60–120 times a second). It looks the same and uses a fraction of the power.
- **Smaller app.** The APK now carries the map engine only for ARM phones and tablets (64- and 32-bit), dropping the two x86 emulator copies: about 27 MB smaller (74 MB → about 47 MB). The app no longer installs on x86 emulators or Intel Chromebooks.

### Fixed
- The wind gauge's "target" speed label could be cut off at the edge; it now sits on the inner side of the dot and stays inside the gauge.
- The weather box read "Updated updating…" during an update; it now reads "Updating…" (and "Never updated" before the first one).
- The heading box showed "---°" with no course yet; it now shows a dash.
- The router treated water starting exactly at the limit (for example 24–30 ft areas with a 24 ft limit) as too shallow, because of feet-to-meters rounding. It now matches the chart shading.

### Planned for this release
- Store description (with the name note) once the app goes to a store. It must say up front that the charts, weather and routing cover the Great Lakes only, and that the celestial navigation trainer works anywhere in the world.

## 0.7.1
- Turned off R8 code shrinking in release builds (0.7 crashed on start).

## 0.7
- Downloadable lake charts from the GitHub `charts` release, with a first-launch lake picker and update checks.
