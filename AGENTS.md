# Notes for coding agents

## Layout

- `rules/`: plain Kotlin. Decides a flyer's status from recognized text. No Android code.
- `app/`: Android app. Camera, AR and screens.

## Build

Java 17 or later is required. On Windows, Android Studio's own runtime works:

```powershell
$env:JAVA_HOME = "C:/Program Files/Android/Android Studio/jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA/Android/Sdk"
./gradlew assembleDebug test lint
```

CI runs the same Gradle tasks. Warnings from the compiler and lint fail the build.

## Trial build

The app is currently a trial that measures reading, edge finding, pin drift, speed and heat.
It writes `log.jsonl` and sample frames to
`/sdcard/Android/data/io.github.nicholasgower.contraflyertriage/files/trial/` on the phone.
Copy them to `trial-data/`, which Git ignores, then delete them from the phone.

`PhotoReadingTest` reads local photos on a connected phone or emulator:

1. Push them to `files/photos/` in the same app folder.
2. Run `chmod 777` on the folder and `chmod 666` on the files, or the app cannot see them.
3. Run the test with `adb shell am instrument`, then read the `PhotoReading` log tag.
4. Delete the folder.

Do not use `connectedAndroidTest` for this. It uninstalls the app, which deletes the photos and trial logs.

## Rules

- Never commit photos, trial recordings, signing keys, passwords or local settings.
- Sample flyer text must have personal names removed.
- Tests must not open a desktop window. Run an emulator with `-no-window`.
- Keep local builds to about four parallel jobs. `gradle.properties` sets this.
- Submit work as pull requests with conventional commits.
- A wrong "Toss" is the costliest mistake. When unsure, the status is "Check".
