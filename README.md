# Fourth Better – Work Schedule, Faster & Cleaner

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Tests](https://img.shields.io/badge/tests-124%20passing-brightgreen)
![No internet](https://img.shields.io/badge/internet%20permission-none-blue)
![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)

**A quicker way to see your work schedule.** My workplace gives us our rotas through the official
**Fourth** staff app. It opens on a busy feed of news and posts, and its other pages can take a long
time to load, when all I want is to see when I'm working. **Fourth Better** opens straight on my
schedule: a month calendar and my upcoming shifts, there the moment the app opens and readable even
offline. That's where the name comes from: Fourth, but better for the one thing I open it for.

It fetches the schedule from the Fourth app by itself (Fourth has no calendar feed, export or API for
staff), then adds what the official app doesn't: how much sleep and free time I get between shifts, its
own work alarm, and an alert when the rota changes.

This is the **Android** app. There is also an [iPhone version](https://github.com/REralph/fourth-better-work-schedule-ios),
which reads the schedule from a screenshot.

<table>
  <tr>
    <th width="33%">The schedule</th>
    <th width="33%">Its own work alarm</th>
    <th width="33%">Change history</th>
  </tr>
  <tr>
    <td width="33%"><img src="docs/screenshots/schedule.png" width="230" alt="A month of shifts, and today's plan: when to finish, relax, sleep and leave"></td>
    <td width="33%"><img src="docs/screenshots/alarms.png" width="230" alt="A morning alarm set two hours before the shift, with other times for midday and afternoon shifts"></td>
    <td width="33%"><img src="docs/screenshots/history.png" width="230" alt="A shift that moved and one that was removed, with the old and new times"></td>
  </tr>
</table>

*Pictures from an emulator, with a made-up rota.*

## Highlights

- **Opens straight on your schedule.** No feed and no waiting for pages: the shifts are stored on the
  phone, so the calendar and the day-by-day list show at once, always on today.
- **Reads another app's screen safely.** An Android **AccessibilityService**, limited to the Fourth app,
  parses the "My Schedule" screen into shifts. A nightly check runs when the phone is unlocked, behind
  a full-screen cover that says what it is doing and how long it usually takes, so Fourth never pops up
  during the day. Opening My Schedule yourself is captured too. Fourth's own notifications only mark the
  rota as due for a refresh.
- **Sleep and routine planner.** It works backwards from the next shift: when to leave, when to wake,
  when to go to bed for the sleep you want (with a latest-bedtime limit), and how much personal time is
  left after travelling home. Short nights are flagged in red, and if you stay up past your bedtime the
  night is worked out again from that moment.
- **Its own work alarm.** It rings on working days only. Morning, midday and afternoon shifts each have
  their own alarm: a number of hours before the start, or a set time. Choose any alarm sound or song, test
  it in ten seconds, and snooze or dismiss it over the lock screen. It re-sets itself after every rota
  change and reboot, and warns you if a phone setting would keep it silent.
- **Change detection.** A new, moved or removed shift is reported, kept in a history and marked on the
  calendar with a neon **C**. A **!** marks a shift that starts earlier than the day before's.
- **Shares only what is needed.** Shift start and end times are offered to my other app,
  [ME](https://github.com/REralph/me-self-improvement-android), through a **ContentProvider** protected by a
  signature permission. The job title, workplace, notifications and raw screen text are never shared.
- **Private by design.** There is **no INTERNET permission**: nothing leaves the phone.
- A month calendar that scrolls freely with a day-by-day timeline below it, and a light that follows the
  day you scroll to. A "Connect work schedule" flow sets it up for new users.

## Tech stack

Kotlin · Jetpack Compose (Material 3) · Room · AccessibilityService · NotificationListenerService ·
AlarmManager (exact alarm clock) · ContentProvider · BroadcastReceivers · JUnit (124 unit tests, run on
every push by GitHub Actions)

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
