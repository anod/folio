# Folio

Native Android stock watchlist and home-screen widget. Quotes and company statistics are fetched directly from Yahoo Finance's unofficial chart and fundamentals endpoints; no account or backend is required. The provider receives requested symbols and the device IP address. Data may be delayed or unavailable, and use of the endpoints is subject to the provider's terms.

To update a GitHub release install, open **Settings → App updates → View latest release on GitHub**. Compare the release with the installed version shown in Settings. If it is newer, download and open the signed APK from the release assets to update in place. Folio does not check for updates in the background or install them automatically.

## Download a PR APK

Every pull request runs the **Android APK** workflow: it builds a debug APK, runs unit tests and lint, and uploads `folio-debug-<PR number>`. Open the PR's **Checks**, select **Build debug APK and check**, then follow **Download APK artifact** in the run summary (or select the artifact under **Artifacts**). Sign in to GitHub to download the ZIP, extract `app-debug.apk`, and install it on Android 8.0 or newer. Artifacts expire after 30 days; a rerun creates a new download.

These APKs are debug-signed test builds, not production releases. Only install builds from PR authors and changes you trust. CI does not run device tests or request live quotes. It also runs on pushes to `main` and can be started manually from **Actions**.

Trusted repository builds reuse the Pixel development debug certificate, so their APKs update the development install without resetting watchlist/preferences. The keystore is stored only in the encrypted `ANDROID_DEBUG_KEYSTORE` Actions secret (base64-encoded standard Android debug keystore), never in Git or APK artifacts, and is removed from the runner after each job. Missing or mismatched secrets fail trusted builds explicitly. This is a debug key, not a release signing key.

CI passes its temporary keystore path explicitly through `FOLIO_DEBUG_KEYSTORE` and verifies the finished APK's certificate before upload. Local builds keep Android's normal debug keystore unless that environment variable is set.

Fork PRs never receive that secret and use an isolated runner debug key instead, with a warning in the run summary. Their APKs cannot update the regular development install in place. Do not switch to `pull_request_target` to expose signing secrets to fork code.

## Build

Install JDK 17 or newer and Android SDK platform 36. Set `ANDROID_HOME` or create `local.properties` with `sdk.dir`. On Windows:

```powershell
android build '.?app:assembleDebug' -- --max-workers=2 --no-daemon
android build '.?app:testDebugUnitTest' -- --max-workers=2 --no-daemon
```

The debug APK is `app\build\outputs\apk\debug\app-debug.apk`. Alternatively use `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --max-workers=2`.

With a device connected, `android build '.?app:connectedDebugAndroidTest' -- --max-workers=2 --no-daemon` runs the screen tests. Their fake provider and separate test preferences are confined to the instrumentation test; they do not populate the production watchlist. Tests cover light/dark screens, 150% font scaling, adding and reopening a saved stock, navigation feedback, and production Glance RemoteViews in bounded compact/wide/tall hosts. Labeled screenshots are written to the app's cache as `fixture-*.png` and can be removed after review. A bounded test host is not a substitute for launcher pin/resize testing.

Add an exact symbol in Folio, then use the widget picker or the Widgets screen to request a home-screen widget. Each widget can select and order stocks independently, with the first featured in smaller sizes; touch and hold a widget and choose its launcher settings to reconfigure it. The refresh icon requests an update. Preview and widget use the same presentation model and persisted snapshots. Native Compose previews adapt the presentation; actual Glance widgets omit less important details at smaller launcher sizes.

On Android 12 and newer, the app, launcher icon, and widgets using the **System** appearance follow the device's wallpaper colors and light/dark theme. The launcher can also tint the monochrome icon when themed icons are enabled. Existing widgets retain their chosen Graphite, Sage or Paper appearance; choose System in their settings to follow the device. Older Android versions use Folio's coordinated light/dark colors. Widget colors refresh after wallpaper notifications, light/dark changes while Folio is running, and normal widget updates; timing depends on Android and the launcher.

**Stock price time** is the provider's price timestamp. **Last successful refresh** records receipt of a usable response, even if its stock price time is older. **Last refresh attempt** includes failures. Widgets show abbreviated `Quote` and `Fetched` times in the device's time zone. Detail shows the quote's exchange-local time and any refresh failure; the Data tab has the full timestamps and the outcome of the latest attempt. Failed requests retain the previous snapshot and both successful timestamps. Unknown price timestamps remain unknown; previous-close fallback is explicitly labeled.

Stock detail keeps the regular-session price and daily change separate from any newer pre-market or after-hours price. Extended-hours change is measured from the regular price. The 1D chart marks the previous close with a dashed line and draws extended hours in a muted color. It uses the saved quote; 5D (five trading days), 1M, 6M, YTD, 3M and 1Y charts load on demand. Charts retain provider timestamps and label the exchange time zone. Older cached snapshots without timestamps show a notice until refreshed. History requests never replace the daily quote or widget sparkline.

The chart grows to use spare space above the bottom navigation. When the details need more room, the chart keeps its minimum height and the page scrolls. Labels mark the highest and lowest sampled prices in the selected range. Touch the chart and slide horizontally to follow the nearest sample with a vertical guide, price, and timestamp when available. Lift your finger to return to the highlights. A vertical swipe still scrolls the screen.

Below the chart, detail shows the open, day high and low, and 52-week range when reported. Session statistics and fundamentals stack on narrow screens and sit side by side when there is room. Each fundamental retains its reporting date; when all dates match, the panel shows it once. Opening detail fetches these statistics when missing or more than a day old; widgets do not request them. Unreported figures and empty groups are hidden. A failed fetch keeps saved figures and offers a retry. All requests share the provider rate limit.

A dot before each ticker shows trading status in the widget, preview, watchlist, detail, Data and Add screens. **Green** means the saved quote has a live (not previous-close) price inside the provider-reported regular session that contains the current time. **Gray** means anything else: closed, holiday, not yet refreshed today, missing or implausible session data, or a fetch too old to judge. Accessibility labels separate "Not trading now" (a recent fetch outside the reported session) from "Trading status unknown". The dot uses only provider session metadata, not an exchange calendar, so it is not a guarantee. Widgets turn gray at the reported session end without a network request; turning green always needs a new fetch.

WorkManager updates widgets on a best-effort 15, 30 or 60 minute schedule while at least one widget exists; Android can delay it. Recent provider-supplied regular-session boundaries slow automatic checks outside the reported session to at most hourly. Unknown or old boundaries are never treated as a holiday calendar. Manual refresh bypasses that session heuristic but not backoff or provider rate limits. Transient failures use capped exponential backoff; a worker performs at most three immediate retry attempts and the normal periodic schedule remains best effort. HTTP 429 pauses requests across symbols until the provider's `Retry-After`, or for 15 minutes when absent. These limits persist across process restarts.

## Limitations

Scheduled work waits for connectivity rather than recording an offline attempt; manual refresh reports network errors and preserves cached data. The provider does not supply a complete exchange calendar, so no market-open or real-time guarantee is implied. Launcher sizing, Android battery restrictions and transparency over a wallpaper affect appearance and timing. The Yahoo endpoint is unofficial and needs a terms review before distribution.

## Design and publication readiness

The original visual study is `docs\design\index.html`. The native app keeps its graphite/sage/paper palette, rounded surfaces, price-first hierarchy, list sparklines and separate data-review cards. It uses accessible native Material controls rather than copying the prototype's tiny web fonts or touch targets. The widget layout follows [Android widget guidance](https://developer.android.com/design/ui/mobile/guides/widgets), including distinct responsive layouts and 48 dp refresh/settings targets.

This small single-module implementation persists atomic JSON snapshots and widget preferences in private SharedPreferences, rather than the plan's proposed Room/DataStore split. There is no account, analytics SDK, embedded API credential, or backup/device-transfer of watchlist data. Widget-only periodic, manual and retry jobs are cancelled when the last widget is removed.

Before wider distribution, review the market provider's terms, choose the repository license, and retain the release signing key securely outside Git. Live-provider acceptance remains separate from deterministic fixture tests; provider rate limits are honored without bypass or silent fallback. Dependency/target-SDK upgrade warnings should be reviewed before a store release. Debug APKs, signing keys, local SDK paths and environment files are ignored. Repository publication and an app-store release are separate steps.
