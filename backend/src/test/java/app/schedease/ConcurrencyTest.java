package app.schedease;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Many people acting at the same moment must still produce exactly one confirmed slot. */
class ConcurrencyTest extends ApiTestBase {
    static final int PEOPLE = 6;

    @RepeatedTest(3)
    void simultaneousLastVotesConfirmExactlyOnce() throws Exception {
        LocalDate mon = nextMonday();
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < PEOPLE; i++) tokens.add(signUp("Person" + i));
        long team = createTeam(tokens.getFirst(), "Race");
        for (String t : tokens.subList(1, PEOPLE)) join(t, team, tokens.getFirst());
        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", tokens.getFirst(),
                meetingRules("Race", mon, mon, "09:00", "12:00", 60, 1)));
        long id = meeting.path("id").asLong();
        List<Long> slots = slotIds(meeting);

        // Half prefer slot 0, half prefer slot 1, and everyone also accepts slot 2:
        // slot 2 wins with 6 votes whichever order the votes land in.
        List<Callable<Integer>> votes = new ArrayList<>();
        for (int i = 0; i < PEOPLE; i++) {
            String t = tokens.get(i);
            List<Long> pick = List.of(slots.get(i % 2), slots.get(2));
            votes.add(() -> vote(t, id, pick).status());
        }
        assertEquals(List.of(200, 200, 200, 200, 200, 200), runAtOnce(votes));

        JsonNode result = ok(get("/api/meetings/" + id, tokens.getFirst()));
        assertEquals("CONFIRMED", result.path("status").asString());
        assertEquals(meeting.path("slots").get(2).path("startsAt").asString(), result.path("startsAt").asString());
        assertEquals(PEOPLE, confirmations(id), "each member is told exactly once");
    }

    @Test
    void organiserClosingWhileTheLastVoteArrivesConfirmsOnce() throws Exception {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        long team = createTeam(ava, "Race");
        join(ben, team, ava);
        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Race", mon, mon, "09:00", "12:00", 60, 1)));
        long id = meeting.path("id").asLong();
        List<Long> slots = slotIds(meeting);
        ok(vote(ava, id, List.of(slots.get(0))));

        // Ben votes for slot 1 while Ava closes voting: either may go first, never both.
        List<Integer> statuses = runAtOnce(List.of(
                () -> vote(ben, id, List.of(slots.get(1))).status(),
                () -> post("/api/meetings/" + id + "/close", ava, null).status()));

        assertEquals("CONFIRMED", ok(get("/api/meetings/" + id, ava)).path("status").asString());
        assertEquals(2, confirmations(id));
        // Whoever lost the race got a clear "already closed" answer rather than a second confirmation.
        assertEquals(1, statuses.stream().filter(s -> s == 200).count(), statuses.toString());
        assertEquals(1, statuses.stream().filter(s -> s == 409).count(), statuses.toString());
    }

    @RepeatedTest(5)
    void twoMeetingsSharingAMemberNeverTakeTheSameTime() throws Exception {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        String chloe = signUp("Chloe");
        long one = createTeam(ava, "One");
        join(ben, one, ava);
        long two = createTeam(ava, "Two");
        join(chloe, two, ava);
        JsonNode a = ok(post("/api/teams/" + one + "/meetings", ava, meetingRules("A", mon, mon, "09:00", "11:00", 60, 1)));
        JsonNode b = ok(post("/api/teams/" + two + "/meetings", ava, meetingRules("B", mon, mon, "09:00", "11:00", 60, 1)));
        long idA = a.path("id").asLong();
        long idB = b.path("id").asLong();
        ok(vote(ava, idA, List.of(slotIds(a).getFirst())));
        ok(vote(ava, idB, List.of(slotIds(b).getFirst())));

        // The last vote on each meeting lands at the same moment, both for 09:00.
        assertEquals(List.of(200, 200), runAtOnce(List.of(
                () -> vote(ben, idA, List.of(slotIds(a).getFirst())).status(),
                () -> vote(chloe, idB, List.of(slotIds(b).getFirst())).status())));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM meetings WHERE status = 'CONFIRMED'", Integer.class));
    }

    int confirmations(long meetingId) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE meeting_id = ? AND message LIKE '%is confirmed for%'",
                Integer.class, meetingId);
    }

    /** Starts every task at the same instant and returns their results in order. */
    static <T> List<T> runAtOnce(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) futures.add(pool.submit(() -> { go.await(); return task.call(); }));
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) results.add(f.get());
            return results;
        } finally {
            pool.shutdown();
        }
    }
}
