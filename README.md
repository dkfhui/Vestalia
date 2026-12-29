# Vestalia

Vestalia is a personal project to build an Android app that monitors a [FireBoard](https://www.fireboard.com/) thermometer by calling its public API directly, with no server in between.

The app is in `app/`. It currently shows a placeholder screen.

## Building

You need the Android SDK (platform 36), either through Android Studio or with `ANDROID_HOME` set.

| Task                           | Description                                       |
|--------------------------------|---------------------------------------------------|
| `./gradlew build`              | Build everything                                  |
| `./gradlew :app:assembleDebug` | Build `app/build/outputs/apk/debug/app-debug.apk` |
| `./gradlew :app:installDebug`  | Install it on a connected phone or emulator       |
