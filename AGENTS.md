# SchedEase: notes for agents

- Expo app at the root (`App.js`, `screens/`, `src/`); Spring Boot API in `backend/`. How it works: `docs/WALKTHROUGH.md`.
- Run: `docker compose up -d --build` (API 127.0.0.1:8090, web 127.0.0.1:8091, compose project `schedease`). Stop with `docker compose down`.
- Test: `docker compose up -d db && docker compose run --rm test`. All back-end tests must pass. Java and Maven are not installed on the host; build only through Docker.
- Schema changes go in a new Flyway file `backend/src/main/resources/db/migration/V<n>__*.sql`; never edit an applied one.
- Every team or meeting endpoint must check membership with `Db.requireMember` (or `MeetingService.get`/`lockForUpdate`). Every change to a meeting must go through `lockForUpdate`.
- Design: black ink on warm paper, hairline borders, the calendar "date block" from the logo; shared pieces in `src/ui.js`. Check UI changes in a browser at 390 px and 1280 px wide and look at the screenshots.
- Config lives in a git-ignored `.env` (see `.env.example`). Google Calendar sync is optional and untested against real Google.
- No commits, pushes or deployments without the owner's say-so.
