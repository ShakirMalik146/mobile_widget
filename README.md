# Data Usage Widget (Android)

A home-screen widget with four rings in the style of the reference design. Each ring shows,
as a percentage, how much of the data allowance a period has used: **Day** (orange),
**Week** (green), **Month** (blue) and **Year** (purple). The rings can show mobile data,
Wi-Fi or both combined. Each ring also shows the amount used in GB or MB. No root is needed.
Works on Android 8.0 and newer.

## What the rings mean

Each ring is the data used in that period divided by the allowance for that period. The
allowance comes from the monthly limit set in the app:

| Ring  | Period                              | Allowance            |
|-------|-------------------------------------|----------------------|
| Day   | today                               | monthly limit / 30   |
| Week  | the last 7 days                     | monthly limit x 7/30 |
| Month | the current billing cycle           | monthly limit        |
| Year  | the last 365 days                   | monthly limit x 12   |

## Live updates (optional)

Android does not let a widget refresh continuously on its own. The app therefore has a
**Live updates** switch. When it is on, a small foreground service reads the phone's interface
counters about every 2 seconds while the screen is on and adds the difference to a baseline
taken from Android's usage records. While the screen is off it mostly sleeps.

Live mode shows a permanent notification with a **Stop** button, asks once for permission to
show notifications, and uses more battery. It is off by default; the normal mode refreshes
about every 15 minutes and whenever the widget is tapped.

## Getting it onto a phone (nothing to install on the PC)

The app is built in the cloud by GitHub. Only a free GitHub account and the phone are needed.

1. On github.com create a new **public** repository and leave it empty (no README, no licence).
2. Put this folder into that repository. Either
   - share the repository address in chat so the upload is done for you, or
   - on the repository page choose *Add file > Upload files* and drop the `DataUsageWidget` folder.
3. Wait about 5 minutes. In the repository, the **Actions** tab shows **Build debug APK**;
   a green tick means the app is ready.
4. On the phone, open this address in the browser (replace the two placeholders):

   `https://github.com/<user>/<repository>/releases/download/latest/app-debug.apk`

   Android asks whether the browser may install apps: allow it, then tap *Install*.
   Every new build replaces the file at the same address.

## Using it

1. Open *Data Usage Widget* once. Choose what the rings show (mobile data, Wi-Fi or both),
   set the monthly limit and the day your billing cycle starts.
2. Long-press an empty spot on the home screen, choose *Widgets* and drag *Data Usage Widget* out.
3. Tap the widget to open the settings, which also refreshes it. It refreshes by itself about
   every 15 minutes.

## Where the numbers come from

Android itself keeps usage records per network type, which the app reads through
`NetworkStatsManager`. On phones that refuse that query the app falls back to the
`TrafficStats` interface counters; every ring then shows the same approximate figure,
and the app says so. Android keeps a limited amount of history, so on some phones the
Year ring cannot see the full 365 days.

## Project layout

```
app/src/main/java/com/example/datausagewidget/
  DataUsageWidgetProvider.kt  draws the rings and handles taps
  UsageRepository.kt          reads usage for the day, week, cycle and year
  WidgetScheduler.kt          periodic 15-minute refresh (WorkManager)
  WidgetUpdateWorker.kt       the background job that performs the refresh
  LiveUpdateService.kt        optional live mode, updates about every 2 seconds
  Prefs.kt                    stores the limit, cycle day and network mode
  Format.kt                   byte / percent / date formatting
  MainActivity.kt             settings screen
app/src/main/res/
  layout/widget_data_usage.xml   widget layout
  layout/activity_main.xml       settings screen layout
  values*/                       text, colours, styles, sizes (light and dark)
  drawable/                      widget background, launcher icon
  xml/widget_info.xml            widget size and update frequency
.github/workflows/build-apk.yml  cloud build that produces the APK
```
