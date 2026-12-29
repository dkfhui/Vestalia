# Vestalia

Vestalia is a personal project to build an Android app that monitors a [FireBoard](https://www.fireboard.com/) thermometer by calling its public API directly.

The repository currently holds only the Gradle setup. There is no app module yet.

## Project layout

| Path                        | Purpose                                              |
|-----------------------------|------------------------------------------------------|
| `settings.gradle.kts`       | Project name and repositories. Add new modules here. |
| `build.gradle.kts`          | Root build file                                      |
| `gradle/libs.versions.toml` | Shared plugin and library versions                   |

## Building

| Task              | Description      |
|-------------------|------------------|
| `./gradlew build` | Build everything |
| `./gradlew clean` | Delete `build/`  |
