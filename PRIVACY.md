# Privacy Policy: Third Coast Sailing

**Effective date:** November 29, 2026

Third Coast Sailing is a free, open-source Android app for sailing the Great Lakes and the US coast. This policy explains what the app does with your data. In short: **it collects nothing, sends nothing about you to the developer, and keeps your data on your phone.**

## What the developer collects

Nothing. The app has no accounts, no sign-in, no analytics, no advertising, no crash reporting and no tracking of any kind. The developer runs no server, so there is nowhere for your data to be sent.

## Location

The app uses your phone's GPS location to show your position on the chart, run the sailing gauge, record your track, watch your anchor and mark a man-overboard position. With your permission, it can keep using location while the screen is off, so the track and anchor alarm keep working; a notification shows whenever this is running. The anchor alarm keeps running if the app is swiped away, until you switch it off in the app or from its notification.

Your location is used only on your phone. It is never sent to the developer or to anyone else. Weather, wave and current forecasts are downloaded for the whole lakes and coastal regions you have installed, not for your position.

## Sensors

The app reads the phone's barometer for the barograph, and its motion sensors for the star finder and for pointing the phone at your anchor. These readings stay on your phone.

## Garmin watch (optional)

If you use the Third Coast Sailing watch app, the app sends the watch what its screens show: forecast wind and waves, depth, your route, the anchor position and the MOB position. It goes through the watch's phone app (Gadgetbridge or Garmin Connect) on your phone, and the watch app's requests reach the app through a small server that only accepts connections from the phone itself (127.0.0.1). To tell Gadgetbridge which watch to send to, the app asks for Android's "Nearby devices" permission and reads the list of your phone's paired Bluetooth devices; it keeps only your watch's Bluetooth address and name, on your phone. Nothing is sent to the developer or to any server. You can forget the paired watch from the watch box in the menu.

## Data stored on your phone

Your tracks, anchor position, man-overboard mark, barograph log, routes, celestial workbook, boat settings and downloaded charts and forecasts are stored in the app's private storage on your phone. They are not uploaded anywhere, and they are excluded from Android's cloud backup and phone-to-phone transfer. Uninstalling the app deletes them. If you choose to, you can save a backup file of your boats, track, route, barograph log, Celestial workbooks and settings (menu → Backup), or a copy of your charts, to your phone's Downloads folder; the app never does this by itself, the file stays on your phone unless you move it, and you can restore from it after reinstalling.

## Network connections

The app connects to these public services to download data. It sends them no personal information, but like any website they see your IP address when you connect, under their own privacy policies:

| Service | What the app downloads |
|---|---|
| NOAA National Weather Service (tgftp.nws.noaa.gov) | Wind forecasts |
| NOAA NCEP (nomads.ncep.noaa.gov) | Wave forecasts |
| NOAA GLERL (apps.glerl.noaa.gov) | Great Lakes surface currents (only while Currents is switched on) |
| NOAA National Data Buoy Center (ndbc.noaa.gov) | Live buoy reports |
| GitHub (github.com) | Chart files |

## Calls and websites

A marina's Call and Website buttons hand the phone number or address to your phone's dialer or web browser. The app does not see or record what happens there.

## Sharing

The app shares no data with anyone, sells nothing, and uses no third-party libraries that collect data.

## Children

The app is not directed at children and collects no data from anyone, including children.

## Changes

Any change to this policy will be published at this address, with a new effective date. The full history of changes is in this repository's commit history.

## Contact

Questions about this policy can be asked on the project's issue page: https://github.com/HappyRock616/Third-Coast-Sailing/issues
