# Fourth Better

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Tests](https://img.shields.io/badge/tests-90%20passing-brightgreen)
![No internet](https://img.shields.io/badge/internet%20permission-none-blue)
![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)

An Android app I built for my own shift work. My workplace publishes rotas only inside the **Fourth**
staff app, which has no calendar feed, export or API for staff. Fourth Better reads my schedule from
Fourth's screen by itself, works out how much real sleep and free time I get between shifts, rings its
own alarm on working days and tells me when the rota changes.

## Highlights

- **Reads another app's screen safely.** An Android **AccessibilityService**, limited to the Fourth app,
  parses the "My Schedule" screen into shifts. A nightly check runs when the phone is unlocked, behind
  a full-screen cover so Fourth never pops up during the day, and opening My Schedule yourself is
  captured too. Fourth's own notifications only mark the rota as due for a refresh.
- **Sleep and routine planner.** It works backwards from the next shift: when to leave, when to wake,
  when to go to bed for the sleep you want (with a latest-bedtime limit), and how much personal time is
  left after travelling home. Short nights are flagged in red.
- **Its own work alarm.** It rings on working days only (earlier for early shifts, never later than
  09:00), shows over the lock screen with snooze and dismiss, and re-sets itself after every rota change
  and reboot.
- **Change detection.** A new, moved or removed shift is noticed and reported.
- **Shares only what is needed.** Shift start and end times are offered to my other app,
  [Mimi](https://github.com/REralph/mimi-desktop), through a **ContentProvider** protected by a
  signature permission. The job title, workplace, notifications and raw screen text are never shared.
- **Private by design.** There is **no INTERNET permission**: nothing leaves the phone.
- Scrolling month calendar with a day-by-day timeline, a light that follows the day you scroll to, and
  a Settings page with a "Connect work schedule" flow for new users.

## Tech stack

Kotlin · Jetpack Compose (Material 3) · Room · AccessibilityService · NotificationListenerService ·
AlarmManager (exact alarm clock) · ContentProvider · BroadcastReceivers · JUnit (90 unit tests)

## Build and run

Open the project in Android Studio, or from a terminal with the Android SDK installed:

```bash
gradlew testDebugUnitTest   # run the unit tests
gradlew assembleDebug       # build app/build/outputs/apk/debug/app-debug.apk
```

On the phone, choose **Fourth** as your work app, then switch on Fourth Better's screen reading
(Accessibility) and notification access yourself in Android's settings: the app never turns them on
for you. Android 8.0 or newer.

## Licence

[MIT](LICENSE) © 2026 Ralph Estrocio

*Fourth Better is an independent personal project. It is not affiliated with, endorsed by or connected
to Fourth; "Fourth" is a trademark of its owner. The app only reads the signed-in user's own schedule,
on their own phone.*
