# How SchedEase works

## The pieces

```
Expo app (iOS / Android / web)  ──HTTPS + Bearer token──►  Spring Boot API  ──JDBC──►  PostgreSQL
   App.js, screens/, src/                                  backend/src/main/java       Flyway migrations
```

- **App** (`App.js`, `screens/`, `src/`): React Native with Expo SDK 58. One code base runs on phones and in the browser (react-native-web). `src/api.js` is the only place that talks to the server; the address comes from `EXPO_PUBLIC_API_URL`. `src/ui.js` holds the shared look (buttons, cards, the calendar "date block" taken from the logo).
- **API** (`backend/`): Spring Boot 4 on Java 25, plain SQL through `JdbcTemplate` (no ORM, so every query is visible), Flyway for the schema (`V1__schema.sql`).
- **Database**: PostgreSQL. Instants are stored as `timestamptz`; a meeting's daily hours are wall-clock `time` values plus an IANA time zone name.

## Following one meeting through the code

1. **Sign up / log in** (`AuthController`). Passwords are hashed with PBKDF2-HMAC-SHA256, 600,000 iterations and a random salt (`Passwords.java`, JDK only). Login returns a random 256-bit token; the database stores only its SHA-256 hash with an expiry 7 days out (`sessions` table). `AuthInterceptor` checks `Authorization: Bearer ...` on every `/api/**` request except sign-up, login, health and the Google callback, and puts the user id on the request.
2. **Team and invite** (`TeamController`). Creating a team generates a random invite code. Joining with it is idempotent (`ON CONFLICT DO NOTHING`) and notifies the other members.
3. **Busy times** (`EventController`, `IcsParser`). Added by hand, imported from a `.ics` file (re-importing replaces the previous import), or copied from Google (`GoogleCalendarController`, optional).
4. **Create a meeting** (`MeetingService.create`). Validates the rules, collects every member's busy events plus their other confirmed meetings, and calls `SlotFinder.find`. If nothing works it answers 422 and the transaction rolls back, so no empty meeting is left behind. Otherwise it stores up to 8 candidate slots and notifies the team.
5. **Vote** (`MeetingService.vote`). Locks the meeting row, replaces the caller's ticks, records that they responded, and if nobody is still waiting applies the finalising rule.
6. **Finalise** (`MeetingService.finalise`). Most votes wins; ties go to the earlier slot. Each picked slot is checked again first, because someone may have become busy, joined another meeting, or the time may have passed since it was suggested. If none still works, new times are proposed and voting restarts. If nobody ticked anything the meeting becomes `NO_COMMON_TIME`. Everyone gets a notification.
7. **Dropout** (`MeetingService.cannotAttend`). Adds a busy event "Can't attend: ..." for that member at the confirmed time, deletes the old candidates and responses, runs the finder again from now, and reopens voting with the earliest new slot announced as the proposal.

## The slot finder

`SlotFinder.find(rules, busy, notBefore, limit)` is a pure function: no database, no clock, so it is easy to test (`SlotFinderTest`).

- For each day in the window (skipping weekends if asked), try start times every 30 minutes from the daily start while the meeting still ends by the daily end.
- Build the local date-time and convert it with the meeting's zone. Local times that do not exist (the hour skipped when clocks go forward) are skipped. Weekly repeats are built with `plusWeeks` on the *local* time, so a 9:00 meeting stays at 9:00 after a daylight-saving change even though its UTC time moves.
- A candidate is kept only if none of its weekly occurrences overlaps any busy interval. Intervals are half-open, `[start, end)`, so a meeting may start the minute a class ends.
- After a slot is kept, later candidates on the same day must start after it ends, so suggestions do not overlap.
- `SlotFinder.spread` then picks which of those to suggest, so the list covers several days and parts of the day instead of eight slots on the first free morning. The earliest slot always stays in.
- The check is "every candidate against every busy interval". With a student group's few hundred events that is instant; a sorted sweep would be the upgrade if it ever is not.

## Main decisions

- **Approval voting instead of one vote each.** Every suggested slot already fits everyone's calendar, so the vote is about preference. Ticking all acceptable slots gives a clear winner faster than ranked choices and matches the original app's checkbox screen.
- **Finalise on the last response, not on a timer.** Simple to explain and to test; the organiser can close early if someone is unresponsive.
- **Row lock for concurrency.** Every change to a meeting starts with `SELECT ... FOR UPDATE` on its row, so concurrent votes and closes run one after another. `ConcurrencyTest` fails if the lock is removed (checked by removing it during development: 4 of 4 race tests failed).
- **A second lock per member when confirming.** The row lock protects one meeting, but a person can be in two teams whose meetings finish voting at the same moment. Confirming therefore also takes a PostgreSQL advisory lock for each member, always in id order so two confirmations can never wait on each other. `twoMeetingsSharingAMemberNeverTakeTheSameTime` covers it.
- **404, not 403, for other teams' data.** `Db.requireMember` hides even the existence of a team from outsiders. 403 is used only when you are in the team but not the organiser.
- **Opaque tokens stored hashed, not JWTs.** Logging out or expiring a session is one `DELETE`/`WHERE`, and a database leak gives no usable tokens.
- **Copy busy times, do not sync.** The `.ics` importer and the Google adapter take a snapshot. It keeps the data model to one table and avoids storing Google refresh tokens.
- **Polling, not push.** The app checks notifications every 30 seconds. The 2024 version used a third-party push service; in-app notifications need no external account.
- **No date-picker library.** Chips, ±30-minute steppers and typed dates work the same on web, iOS and Android, which avoided the web gap of the old native date picker.

## Likely interview questions

**How do you know a suggested time really works for everyone?**
The server, not the app, computes slots from every member's busy times and their other confirmed meetings. `SlotFinderTest` covers touching boundaries, overlaps, overnight events, weekends, zones, daylight saving and weekly repeats, and `MeetingJourneyTest` checks the same thing end to end.

**What happens if two people vote at the same moment?**
Both requests lock the meeting row first, so PostgreSQL makes the second wait until the first commits. The second then sees the first's response, and only one of them can be the "last" voter. The confirm `UPDATE` also only runs while the status is `VOTING`. `ConcurrencyTest` fires six votes at once (three times) and a close-plus-vote race, and checks exactly one confirmation and one notification per member.

**How are time zones handled?**
Busy times and slots are instants (UTC in the database). A meeting's daily hours are wall-clock times in its own IANA zone, converted with `java.time`. The app shows times in the device's zone. Floating times in `.ics` files use the user's zone from sign-up.

**Why PBKDF2 and not bcrypt?**
It is in the JDK, so no extra dependency, and with 600,000 iterations it meets OWASP's current guidance. The stored string includes the iteration count, so it can be raised later without breaking old accounts.

**How does access control work?**
`AuthInterceptor` turns the token into a user id; each team or meeting endpoint then calls `Db.requireMember` (meetings via their team). Busy-event queries always filter by the caller's id. `AccessControlTest` tries every endpoint as an outsider.

**What does "I can't make it" do exactly?**
It marks the confirmed time busy for that person, so the finder will not offer it again, wipes the old votes, runs the finder from now on and reopens voting. The first new slot is announced to everyone as the proposed time. If nothing is left in the window the meeting becomes `NO_COMMON_TIME`.

**What would you change for real users?**
Push or email notifications, two-way calendar sync, password reset, leaving a team, rate-limited login, and a stored (not in-memory) OAuth state if the API ever runs on more than one instance.

**What was in the 2024 version, and what is new?**
2024: the Expo screens (login, teams, meeting configuration, common timeslots, voting progress, pending meetings, reschedule) calling a teammate's back end at hard-coded LAN addresses. 2026: this back end and its tests, the upgrade from Expo SDK 50 to 58, a redesigned app with configuration for the API address, web support, `.ics` import and the optional Google adapter. The old screens were replaced rather than patched because their API calls (for example passwords in URLs) did not fit a secure back end.
