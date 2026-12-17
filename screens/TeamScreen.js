import React, { useState } from "react";
import { Platform, Share, Text, View } from "react-native";
import { api, useLoad, WEB_URL } from "../src/api";
import { Button, Card, Empty, ErrorBanner, Loading, MeetingRow, Screen, Section, Title, styles } from "../src/ui";

export default function TeamScreen({ route, navigation }) {
  const { id } = route.params;
  const { data: team, error, loading, reload } = useLoad(() => api(`/teams/${id}`), [id]);
  const [copied, setCopied] = useState(false);

  if (!team) return <Screen>{error ? <ErrorBanner message={error} onRetry={reload} /> : <Loading />}</Screen>;

  const base = Platform.OS === "web" ? window.location.origin : WEB_URL;
  const link = `${base}/?invite=${team.inviteCode}`;

  async function share() {
    if (Platform.OS === "web") {
      await navigator.clipboard?.writeText(link);
      setCopied(true);
    } else {
      await Share.share({ message: `Join ${team.name} on SchedEase: ${link}` });
    }
  }

  return (
    <Screen onRefresh={reload} refreshing={loading}>
      <Title sub={`${team.members.length} member${team.members.length === 1 ? "" : "s"}`}>{team.name}</Title>
      <ErrorBanner message={error} onRetry={reload} />
      <Button title="Find a meeting time" icon="search" onPress={() => navigation.navigate("NewMeeting", { teamId: id, teamName: team.name })} />

      <View style={{ height: 20 }} />
      <Section title="Meetings">
        {team.meetings.length === 0 ? (
          <Card>
            <Empty title="No meetings yet">SchedEase checks everyone's calendar and suggests times that work for all.</Empty>
          </Card>
        ) : (
          team.meetings.map((m) => <MeetingRow key={m.id} meeting={m} onPress={() => navigation.navigate("Meeting", { id: m.id })} />)
        )}
      </Section>

      <Section title="Members">
        <Card>
          {team.members.map((m, i) => (
            <Text key={m.id} style={[styles.body, { paddingVertical: 6 }, i > 0 && { borderTopWidth: 1, borderColor: "#F0EDE6" }]}>
              {m.name}
            </Text>
          ))}
        </Card>
      </Section>

      <Section title="Invite teammates">
        <Card>
          <Text style={styles.muted}>Anyone with this link can join the team.</Text>
          <Text selectable style={[styles.body, { marginVertical: 8, fontWeight: "600" }]}>{link}</Text>
          <Text style={styles.muted}>Invite code: {team.inviteCode}</Text>
          <Button title={copied ? "Link copied" : Platform.OS === "web" ? "Copy invite link" : "Share invite link"} kind="secondary" icon="link" onPress={share} />
        </Card>
      </Section>
    </Screen>
  );
}
