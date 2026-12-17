package app.schedease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/teams")
class TeamController {
    record NewTeam(@NotBlank @Size(max = 80) String name) {}

    record Join(@NotBlank String inviteCode) {}

    record TeamSummary(long id, String name, int memberCount) {}

    record Member(long id, String name) {}

    record Team(long id, String name, String inviteCode, List<Member> members, List<MeetingService.Summary> meetings) {}

    private final Db db;
    private final MeetingService meetings;

    TeamController(Db db, MeetingService meetings) {
        this.db = db;
        this.meetings = meetings;
    }

    @GetMapping
    List<TeamSummary> myTeams(@RequestAttribute long userId) {
        return db.jdbc.query("""
                SELECT t.id, t.name, (SELECT count(*) FROM team_members x WHERE x.team_id = t.id) AS members
                FROM teams t JOIN team_members m ON m.team_id = t.id
                WHERE m.user_id = ? ORDER BY t.name""",
                (rs, i) -> new TeamSummary(rs.getLong("id"), rs.getString("name"), rs.getInt("members")), userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Team create(@RequestAttribute long userId, @Valid @RequestBody NewTeam body) {
        long id = db.jdbc.queryForObject(
                "INSERT INTO teams (name, invite_code, created_by) VALUES (?, ?, ?) RETURNING id",
                Long.class, body.name().trim(), Tokens.random(9), userId);
        db.jdbc.update("INSERT INTO team_members (team_id, user_id) VALUES (?, ?)", id, userId);
        return team(id, userId);
    }

    @GetMapping("/{id}")
    Team team(@PathVariable long id, @RequestAttribute long userId) {
        db.requireMember(id, userId);
        var t = db.jdbc.queryForMap("SELECT name, invite_code FROM teams WHERE id = ?", id);
        List<Member> members = db.jdbc.query("""
                SELECT u.id, u.name FROM users u JOIN team_members m ON m.user_id = u.id
                WHERE m.team_id = ? ORDER BY m.joined_at""",
                (rs, i) -> new Member(rs.getLong("id"), rs.getString("name")), id);
        return new Team(id, (String) t.get("name"), (String) t.get("invite_code"), members,
                meetings.summaries(userId, id));
    }

    /** Joining with the code from an invite link. Joining twice is harmless. */
    @PostMapping("/join")
    @Transactional
    Team join(@RequestAttribute long userId, @Valid @RequestBody Join body) {
        List<Long> ids = db.jdbc.queryForList("SELECT id FROM teams WHERE invite_code = ?", Long.class, body.inviteCode().trim());
        if (ids.isEmpty()) throw ApiException.notFound("Invite");
        long teamId = ids.getFirst();
        int added = db.jdbc.update(
                "INSERT INTO team_members (team_id, user_id) VALUES (?, ?) ON CONFLICT DO NOTHING", teamId, userId);
        if (added == 1) {
            List<Long> others = db.memberIds(teamId).stream().filter(m -> m != userId).toList();
            String teamName = db.jdbc.queryForObject("SELECT name FROM teams WHERE id = ?", String.class, teamId);
            db.notify(others, db.userName(userId) + " joined " + teamName, null);
        }
        return team(teamId, userId);
    }
}
