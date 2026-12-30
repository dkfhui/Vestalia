# Vestalia

Vestalia is a personal project to build an Android app that monitors a [FireBoard](https://www.fireboard.com/) thermometer by calling its public API directly, with no server in between.

The app is in `app/`. You sign in with your fireboard.io account, and it shows the live temperatures of the first FireBoard on that account. A graph shows how each probe's temperature has changed during the latest cook. **Past cooks** lists the cooks that FireBoard has recorded and graphs any one of them. Live updates pause while you look, because FireBoard limits how often the app can ask.

Each probe can have a temperature alert. The app rings like an alarm when the probe gets there, heating up or cooling down. While an alert is waiting, the app keeps reading the FireBoard with the screen off, and shows a notification saying so. It also tells you if a probe with an alert goes 5 minutes without a reading. Alerts don't come back by themselves after the phone restarts; open the app.

The password is sent only to FireBoard and is never saved. The token that FireBoard returns is saved on the phone, encrypted with a key from the Android Keystore.

## Building

You need the Android SDK (platform 37.2), either through Android Studio or with `ANDROID_HOME` set.

| Task                           | Description                                       |
|--------------------------------|---------------------------------------------------|
| `./gradlew build`              | Build everything                                  |
| `./gradlew :app:assembleDebug` | Build `app/build/outputs/apk/debug/app-debug.apk` |
| `./gradlew :app:installDebug`  | Install it on a connected phone or emulator       |
