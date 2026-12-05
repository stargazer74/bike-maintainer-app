# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Android app for **Bike Maintainer** (Kotlin, Jetpack Compose, `minSdk 29`, `targetSdk`/`compileSdk 37`, package and
`applicationId` `de.bikemaintainer.app` – never change it). It is the companion of the web app: the user sets up a
server, logs in (portal) or picks a profile (household), sees the vehicles with their due tasks, records mileage and
maintenance (with measured values, also offline) and photographs worksheets and the odometer. The design and its
decisions are in `docs/specs/2026-11-06-app-v1-design.md` (German); later plans in `docs/plans/`.

Sibling repos: `../bike-maintainer-api` (OpenAPI spec, the contract), `../bike-maintainer-backend`,
`../bike-maintainer-frontend` (web app). The workspace `CLAUDE.md` one level up (GitHub rules, privacy) applies too.

## Commands

```bash
./gradlew assembleDebug testDebugUnitTest koverVerifyDebug   # build, all unit tests incl. Cucumber, coverage (as CI)
./gradlew lintDebug                                          # Android lint; warnings are errors (CI fails on them)
./gradlew :app:testDebugUnitTest --tests '*MeasurementRepositoryTest*'           # one test class
./gradlew :app:testDebugUnitTest --tests '*CucumberTest*maintenance: Recording*'  # one scenario
./gradlew assembleDebug -Pbm.apiSpec=/path/to/maintenance-api.yaml               # spec from elsewhere
./gradlew :app:dependencies --write-locks                    # after changing dependencies (CI checks the locks)
./gradlew koverHtmlReportDebug                               # coverage report
```

The Gradle daemon runs on Java 25 (`gradle/gradle-daemon-jvm.properties`); the app compiles for Java 11. Releases
are signed locally by the maintainer (`docs/release.md`, `scripts/release.sh`); never touch signing keys, never
put key paths or passwords into the repo.

## API client (generated, do not hand-edit)

The REST client `de.bikemaintainer.app.api` (Retrofit + kotlinx.serialization) is generated on every build from
`../bike-maintainer-api/src/main/resources/maintenance-api.yaml` into `app/build/generated/openapi`; nothing is
committed. CI checks out the api branch **of the same name** as the app branch, otherwise `main` – so a cross-repo
feature uses the same branch name everywhere, and a stale api branch of that name (e.g. from a merged PR) silently
gives CI an old spec.

**The app and the server are released separately; the app must cope with a newer server.** Unknown JSON fields are
ignored (`ignoreUnknownKeys`), but an **unknown enum value fails the whole response** in the generated client, and
mappers like `MeasurementTemplate.valueOf(name)` throw on it. When the spec gains an enum value, check what older
app versions do with it and handle unknown values on purpose (see `OlderServerMileageTest` for the reverse case).

## Architecture

| Package | Content |
|---|---|
| `data.network` | `ApiProvider` (Retrofit per server), OkHttp client, in-memory cookie jar, CSRF interceptor, `SessionAuthenticator` (device-token exchange / profile re-select on 401, one at a time), `CleartextGuard` (`http://` only to home-network IPs), error ids |
| `data.storage` | `SettingsStore` (DataStore), `TokenCipher` (Keystore AES-GCM; fake in tests), `FileOfflineStore` (last answers for offline viewing), `FileOutbox` (recordings made offline) |
| `data.repository` | one interface + `Api…Repository` per area; maps generated DTOs to domain models (`…Mappers.kt`); writes are intents (`logMaintenance(…)`) |
| `domain` | app models and pure logic (`Outcome`/`AppError`, input parsing like `DecimalInput`, due notifications, scan and odometer recognition) |
| `ui.<screen>` | Composable screen + ViewModel with `StateFlow`; shared parts in `ui.common`, theme in `ui.theme`, navigation in `ui.navigation.AppNavHost` |
| `sync`, `notifications`, `scan` | WorkManager outbox sending, due-task reminders, CameraX/zxing adapters |
| root | `BikeMaintainerApp`, `AppContainer` (dependencies wired **by hand, no Hilt**), `MainActivity` |

- **Results, not exceptions:** repositories return `Outcome.Success(value, asOf)` / `Outcome.Failure(AppError)`.
  `asOf` set means the value came from the offline store (show the offline notice), `olderOf` combines ages.
- **Offline:** reads go through `callCached` (server answer stored per `OfflineKeys`, served when the server is
  unreachable); recordings without a connection go into the `Outbox` with a client entry id, so resending never
  duplicates. Offline data is cleared on login, profile switch, logout, server switch and account deletion.
- **ViewModels** are created in `AppNavHost` with `viewModelFactory { initializer { … } }` from `AppContainer`
  dependencies; they take repository interfaces, so tests use the fakes in `src/test/.../ui/Fake*Repository.kt`.
- **Texts:** `res/values/strings.xml` (English) and `res/values-de/strings.xml` (German), always both; no fixed UI
  text in code. Accessibility: content descriptions for icons and status, touch targets ≥ 48 dp.
- **Theme:** the web app's dark "Werkstatt" design with orange accent plus a light variant following the system.

## Privacy and scope

- **No Google Play services, no trackers, analytics or crash reporting**; only free dependencies (F-Droid-ready).
  The app talks only to the server the user set up.
- **Stored data:** never email or password; the device token only encrypted with a Keystore key; session cookies
  only in memory; `allowBackup="false"`. No request/response logging in release builds (debug: method, path, status).
- **Registration and profiles yes, subscriptions never:** the app may register an account, but shows no prices,
  subscription or purchase hints (Play policy); those stay in the web app.
- No iOS app for now.

## Emulator

When you start an Android emulator (e.g. to try a change or take screenshots), **never run it headless**
(no `-no-window`): always start it with its window, so the user can watch what happens.

## Tests

- **Unit tests** (JUnit 4, Robolectric, coroutines-test with `MainDispatcherRule`): network behaviour against
  MockWebServer, repositories and mappers, ViewModels with fake repositories, Compose UI under Robolectric.
- **Cucumber** (`app/src/test/resources/features/*.feature`, English, quoted UI text is German): `CucumberTest` runs
  each scenario with the real app under Robolectric against `features/support/FakeBackend.kt`. A request to an
  endpoint the fake does not implement **fails the scenario** – add it to the fake. Steps in `steps/UiSteps.kt`
  (generic, by visible text/label) and `steps/BackendSteps.kt` (seed the fake, assert what the app sent); reuse
  them before adding screen-specific ones. Tags: `@bug @app-<n>` (known bug, skipped until fixed), `@wip` (not
  runnable under Robolectric). Changing a German string means changing the scenarios that quote it.
- **Coverage:** Kover requires ≥ 90 % lines for `data` and `domain` (generated client excluded); `koverVerifyDebug`
  runs in CI.
- Camera flows are not covered by scenarios; their recognition has unit tests (`domain.scan`, `domain.odometer`,
  models documented in `docs/digit-model.md`, `docs/odometer-model.md`).
