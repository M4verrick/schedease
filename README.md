# SchedEase

A mobile and web app that finds a meeting time a whole student project group can make.

Group meetings usually get arranged with polls and links, and when someone's schedule changes the whole thing starts again. In SchedEase each member adds their busy times (by hand or from a calendar file), the app suggests only the slots where **everyone** is free within the group's rules (for example weekdays 9 to 5, one hour, weekly for 4 weeks), members tick the slots they prefer, and the meeting is confirmed automatically. If someone later can't make it, the app proposes the next time that works and tells everyone.

**Project:** started in March 2024 as a student team project for the CS206 module. The original Expo/React Native screens were written by several teammates; see the git history for who contributed what. Extended in 2026: a new back end (this repo's `backend/`), the app upgraded to Expo SDK 58 and redesigned around one coherent flow, web support, `.ics` import, an optional Google Calendar adapter, and automated tests. The 2024 app talked to a separate back end in another repository; none of that code is used here.

## What it does

- **Accounts** with hashed passwords and sessions that expire after 7 days.
- **Teams** with invite links (`http://localhost:8091/?invite=CODE`) or codes.
- **Busy times**: add them by hand, import a `.ics` file (Google Calendar, Outlook, Apple Calendar and most school timetables can export one), or, if the server owner sets it up, copy them from Google Calendar. Teammates never see your event titles.
- **Find a time**: pick a window (next 7/14/28 days), daily hours, weekdays only, length and weekly repeat. The server suggests up to 8 slots when everyone is free, respecting time zones and daylight saving, and avoiding other confirmed meetings of the members.
- **Vote**: tick every suggested slot you'd accept. When the last member answers, the slot with the most votes wins (ties go to the earlier slot), as long as it is still free for everyone; if not, new times are proposed. The organiser can also close voting early.
- **Reschedule**: "I can't make it" on a confirmed meeting blocks that time for you, proposes the next best slot and asks everyone to confirm.
- **In-app notifications** for invites joined, new meetings, confirmations, reschedules and cancellations.

## Run it

Needs Docker. From this folder:

```sh
docker compose up -d --build
```

- App (web): http://localhost:8091
- API: http://localhost:8090/api/health

A demo team is created on first start (fictional people, dates relative to today). Log in as `ava@example.test`, `ben@example.test`, `chloe@example.test` or `dev@example.test`, password `schedease-demo`. Dev still has a vote to cast. `docs/sample-timetable.ics` is a sample file to try the import with.

Stop with `docker compose down` (add `-v` to wipe the database and get a fresh demo next time). Set `SEED_DEMO=false` in a `.env` file (copy `.env.example`) to start empty.

### On a phone or simulator (optional)

```sh
npm install
cp .env.example .env        # then set EXPO_PUBLIC_API_URL to an address your phone can reach
npx expo start              # scan the QR code with Expo Go, or press i / a for a simulator
```

`npm run web` starts the same app in development mode on port 8091 (stop the `web` container first).

## Test

```sh
docker compose up -d db
docker compose run --rm test
```

This runs the back-end suite (JUnit, against a separate `schedease_test` PostgreSQL database):

- `SlotFinderTest`: 18 unit tests for the slot finder (suggestions spread over several days, touching boundaries, overlaps, overnight events, weekdays only, time zones, daylight-saving gaps and weekly repeats).
- `IcsParserTest`: 6 tests for the calendar file reader.
- `MeetingJourneyTest`: the whole journey over HTTP: sign up, team, invite, busy times, `.ics` import, suggestions, votes, confirmation, dropout and re-proposal, plus validation.
- `AccessControlTest`: outsiders get 404 from every team and meeting endpoint; sessions expire; passwords are hashed.
- `ConcurrencyTest`: six people voting at the same instant, and the organiser closing while the last vote arrives, always confirm exactly one slot and notify each member once.
- `GoogleAdapterTest`: the optional Google adapter against a local fake of Google's endpoints.

There are no automated tests for the app's screens; they were checked by hand in a browser at phone and desktop widths.

## Optional: Google Calendar

Off by default. To turn it on, create an OAuth client (type "Web application") in Google Cloud Console, enable the Google Calendar API, add `http://localhost:8090/api/google/callback` as an authorised redirect URI, and put `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `GOOGLE_REDIRECT_URI` in `.env`. A "Copy busy times from Google Calendar" button then appears on the Calendar tab. It asks only for free/busy access and copies the next 60 days once; it stores no Google tokens.

**This adapter has only been tested against a local fake, never against real Google.** Expect to debug it the first time it meets a real account.

## Limits

- Busy times are copied, not synced: re-import the `.ics` file (or reconnect Google) when your calendar changes.
- `.ics` import understands one-off events and daily/weekly repeats; it ignores `EXDATE` exceptions and keeps only the first occurrence of monthly or yearly repeats.
- Notifications are in-app only (the app checks every 30 seconds); there are no push notifications or emails.
- No password reset, account deletion, leaving a team or removing members yet.
- Login has no rate limiting; put the API behind a proxy that limits it before exposing it publicly.
- The Google sign-in state is held in memory, so the API must run as a single instance.
- `npm audit` reports 3 moderate advisories in Expo's build tooling (`minimatch` via `@expo/fingerprint`); the only offered fix downgrades Expo to SDK 52.
- Not deployed anywhere; it runs locally. The web app was checked in Chrome; iOS and Android were not run on a simulator or device (only their JavaScript bundles were built).

## Layout

```
App.js, screens/, src/     Expo app (React Native, also runs on the web)
backend/                   Spring Boot API, Flyway migrations, tests
compose.yaml               PostgreSQL + API + web, and the test runner
docs/WALKTHROUGH.md        How it works and why
```
