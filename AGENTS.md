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

## Rules

- Never commit photos, trial recordings, signing keys, passwords or local settings.
- Sample flyer text must have personal names removed.
- Tests must not open a desktop window. Run an emulator with `-no-window`.
- Keep local builds to about four parallel jobs. `gradle.properties` sets this.
- Submit work as pull requests with conventional commits.
- A wrong "Toss" is the costliest mistake. When unsure, the status is "Check".
