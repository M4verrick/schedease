import React, { useState } from "react";
import { Text, View } from "react-native";
import { api, useLoad } from "../src/api";
import { useSession } from "../src/session";
import { Button, Card, Empty, ErrorBanner, Loading, MeetingRow, Screen, Section, Title, styles } from "../src/ui";

export default function HomeScreen({ navigation }) {
  const { user, invite, clearInvite } = useSession();
  const { data, error, loading, reload } = useLoad(async () => {
    const [meetings, teams] = await Promise.all([api("/meetings"), api("/teams")]);
    return { meetings, teams };
  });

  const meetings = data?.meetings ?? [];
  const now = Date.now();
  const needsVote = meetings.filter((m) => m.awaitingMyVote);
  const upcoming = meetings.filter((m) => m.status === "CONFIRMED" && lastEnd(m) > now);
  const waiting = meetings.filter((m) => (m.status === "VOTING" && !m.awaitingMyVote) || m.status === "NO_COMMON_TIME");
  const open = (m) => navigation.navigate("Meeting", { id: m.id });

  function newMeeting() {
    const teams = data?.teams ?? [];
    if (teams.length === 1) navigation.navigate("NewMeeting", { teamId: teams[0].id, teamName: teams[0].name });
    else navigation.navigate("Teams");
  }

  return (
    <Screen onRefresh={reload} refreshing={loading && !!data}>
      <Title sub={needsVote.length ? `${needsVote.length} meeting${needsVote.length > 1 ? "s need" : " needs"} your vote.` : "You're all caught up."}>
        Hi, {user.name.split(" ")[0]}
      </Title>
      {invite ? <InviteCard code={invite} onDone={clearInvite} navigation={navigation} /> : null}
      <ErrorBanner message={error} onRetry={reload} />
      {loading && !data ? (
        <Loading />
      ) : data && meetings.length === 0 ? (
        <Card>
          <Empty title={data.teams.length ? "No meetings yet" : "Start with a team"}>
            {data.teams.length
              ? "Pick a team and SchedEase will suggest times when everyone is free."
              : "Create a team for your project group, then share the invite link."}
          </Empty>
          <Button title={data.teams.length ? "Find a meeting time" : "Create or join a team"} onPress={newMeeting} />
        </Card>
      ) : (
        <>
          <Group title="Needs your vote" items={needsVote} open={open} />
          <Group title="Coming up" items={upcoming} open={open} />
          <Group title="Waiting on others" items={waiting} open={open} />
          {data ? <Button title="Find a meeting time" icon="add" kind="secondary" onPress={newMeeting} /> : null}
        </>
      )}
    </Screen>
  );
}

function Group({ title, items, open }) {
  if (!items.length) return null;
  return (
    <Section title={title}>
      {items.map((m) => (
        <MeetingRow key={m.id} meeting={m} onPress={() => open(m)} />
      ))}
    </Section>
  );
}

/** End of the last weekly occurrence, so a weekly meeting stays "coming up" until it is over. */
function lastEnd(m) {
  return new Date(m.endsAt).getTime() + (m.repeatWeeks - 1) * 7 * 24 * 3600 * 1000;
}

function InviteCard({ code, onDone, navigation }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  async function join() {
    setBusy(true);
    try {
      const team = await api("/teams/join", { method: "POST", body: { inviteCode: code } });
      onDone();
      navigation.navigate("Team", { id: team.id });
    } catch (e) {
      setError(e.message === "Invite not found" ? "That invite link is no longer valid." : e.message);
      setBusy(false);
    }
  }
  return (
    <Card>
      <Text style={styles.strong}>You've been invited to a team</Text>
      <ErrorBanner message={error} />
      <View style={styles.row}>
        <View style={{ flex: 1, marginRight: 8 }}>
          <Button title="Join team" onPress={join} busy={busy} />
        </View>
        <View style={{ flex: 1 }}>
          <Button title="Not now" kind="secondary" onPress={onDone} />
        </View>
      </View>
    </Card>
  );
}
