import React, { useEffect, useState } from "react";
import { Pressable, Text, View } from "react-native";
import { Ionicons } from "@expo/vector-icons";
import { api, useLoad } from "../src/api";
import { day, range, rulesSummary } from "../src/format";
import { useSession } from "../src/session";
import { Button, Card, DateBlock, ErrorBanner, Loading, Screen, Section, StatusPill, Title, colors, confirm, styles } from "../src/ui";

/** One screen for a meeting's whole life: voting, confirmed, rescheduling, no common time. */
export default function MeetingScreen({ route, navigation }) {
  const { id } = route.params;
  const { user } = useSession();
  const loaded = useLoad(() => api(`/meetings/${id}`), [id]);
  const [meeting, setMeeting] = useState(null);
  const [picked, setPicked] = useState([]);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(null);

  // Keep a local copy so actions can show the server's answer straight away.
  useEffect(() => {
    if (!loaded.data) return;
    setMeeting(loaded.data);
    setPicked(loaded.data.slots.filter((s) => s.mine).map((s) => s.id));
  }, [loaded.data]);

  if (!meeting) return <Screen>{loaded.error ? <ErrorBanner message={loaded.error} onRetry={loaded.reload} /> : <Loading />}</Screen>;

  const isOrganiser = meeting.organiserId === user.id;
  const me = meeting.members.find((m) => m.id === user.id);
  const responded = meeting.members.filter((m) => m.responded).length;

  async function act(name, path, options) {
    setError(null);
    setBusy(name);
    try {
      const result = await api(path, options);
      if (result) {
        setMeeting(result);
        setPicked(result.slots.filter((s) => s.mine).map((s) => s.id));
      }
      return true;
    } catch (e) {
      setError(e.message);
      loaded.reload(); // someone else may have changed the meeting meanwhile
      return false;
    } finally {
      setBusy(null);
    }
  }

  const toggle = (slotId) => setPicked((p) => (p.includes(slotId) ? p.filter((x) => x !== slotId) : [...p, slotId]));

  async function cantAttend() {
    const ok = await confirm(
      "Can't make it?",
      "SchedEase will block this time for you, propose the next time that works for everyone and tell the team.",
      "Find a new time"
    );
    if (ok) act("cant", `/meetings/${id}/cant-attend`, { method: "POST" });
  }

  async function closeVoting() {
    const ok = await confirm("Close voting now?", "The time with the most votes so far will be confirmed.", "Close voting");
    if (ok) act("close", `/meetings/${id}/close`, { method: "POST" });
  }

  async function cancelMeeting() {
    const ok = await confirm("Cancel this meeting?", "Everyone in the team will be told. This cannot be undone.", "Cancel meeting");
    if (ok && (await act("delete", `/meetings/${id}`, { method: "DELETE" }))) navigation.goBack();
  }

  return (
    <Screen onRefresh={loaded.reload} refreshing={loaded.loading}>
      <Title sub={`${meeting.teamName} · ${rulesSummary(meeting)}`}>{meeting.title}</Title>
      <ErrorBanner message={error} />

      {meeting.status === "CONFIRMED" ? (
        <Confirmed meeting={meeting} onCantAttend={cantAttend} busy={busy === "cant"} />
      ) : meeting.status === "NO_COMMON_TIME" ? (
        <Card>
          <StatusPill status="NO_COMMON_TIME" />
          <Text style={[styles.body, { marginTop: 10 }]}>
            No suggested time worked for everyone. Try again with more days, wider hours or a shorter meeting.
          </Text>
          <Button
            title="Set it up again"
            onPress={() => navigation.replace("NewMeeting", { teamId: meeting.teamId, teamName: meeting.teamName })}
          />
        </Card>
      ) : (
        <>
          <Text style={[styles.body, { marginBottom: 12 }]}>
            Everyone is free at these times. Tick every one you'd be happy with; the most popular wins once everybody has answered.
          </Text>
          {meeting.slots.map((s, i) => (
            <SlotChoice key={s.id} slot={s} first={i === 0} checked={picked.includes(s.id)} onPress={() => toggle(s.id)} of={meeting.members.length} />
          ))}
          <Button
            title={me?.responded ? "Update my choices" : picked.length ? `Send my ${picked.length} choice${picked.length > 1 ? "s" : ""}` : "None of these work for me"}
            onPress={() => act("vote", `/meetings/${id}/vote`, { method: "PUT", body: { slotIds: picked } })}
            busy={busy === "vote"}
          />
        </>
      )}

      <Section title={meeting.status === "VOTING" ? `Responses · ${responded} of ${meeting.members.length}` : "Members"}>
        <Card>
          {meeting.members.map((m) => (
            <View key={m.id} style={[styles.row, { paddingVertical: 6 }]}>
              <Ionicons
                name={meeting.status !== "VOTING" ? "person-outline" : m.responded ? "checkmark-circle" : "ellipse-outline"}
                size={20}
                color={m.responded && meeting.status === "VOTING" ? colors.confirmed : colors.muted}
                style={{ marginRight: 10 }}
              />
              <Text style={styles.body}>
                {m.name}
                {m.id === meeting.organiserId ? " (organiser)" : ""}
              </Text>
              {meeting.status === "VOTING" ? (
                <Text style={[styles.muted, { marginLeft: "auto" }]}>{m.responded ? "answered" : "waiting"}</Text>
              ) : null}
            </View>
          ))}
        </Card>
      </Section>

      {isOrganiser ? (
        <Section title="Organiser">
          {meeting.status === "VOTING" ? <Button title="Close voting now" kind="secondary" onPress={closeVoting} busy={busy === "close"} /> : null}
          <Button title="Cancel meeting" kind="danger" onPress={cancelMeeting} busy={busy === "delete"} />
        </Section>
      ) : null}
    </Screen>
  );
}

function SlotChoice({ slot, checked, onPress, of, first }) {
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="checkbox"
      accessibilityState={{ checked }}
      accessibilityLabel={`${day(slot.startsAt)}, ${range(slot.startsAt, slot.endsAt)}, ${slot.votes} of ${of} picked this`}
      style={({ pressed }) => [styles.card, checked && { borderColor: colors.ink, borderWidth: 1.5 }, pressed && styles.pressed]}
    >
      <View style={styles.row}>
        <DateBlock iso={slot.startsAt} />
        <View style={{ flex: 1 }}>
          <Text style={[styles.strong, { fontVariant: ["tabular-nums"] }]}>{range(slot.startsAt, slot.endsAt)}</Text>
          <Text style={styles.muted}>
            {slot.votes} of {of} picked this{first ? " · earliest" : ""}
          </Text>
        </View>
        <Ionicons name={checked ? "checkbox" : "square-outline"} size={26} color={colors.ink} />
      </View>
    </Pressable>
  );
}

function Confirmed({ meeting, onCantAttend, busy }) {
  const weeks = Array.from({ length: meeting.repeatWeeks }, (_, i) => {
    const d = new Date(meeting.startsAt);
    d.setDate(d.getDate() + 7 * i); // same wall-clock time each week, even across daylight saving
    return d;
  });
  return (
    <Card style={{ borderColor: colors.confirmed }}>
      <StatusPill status="CONFIRMED" />
      <View style={[styles.row, { marginTop: 12 }]}>
        <DateBlock iso={meeting.startsAt} size="large" />
        <View style={{ flex: 1 }}>
          <Text style={[styles.title, { fontSize: 24 }]}>{range(meeting.startsAt, meeting.endsAt)}</Text>
          <Text style={styles.muted}>{day(meeting.startsAt)}{meeting.repeatWeeks > 1 ? `, then weekly` : ""}</Text>
        </View>
      </View>
      {meeting.repeatWeeks > 1 ? (
        <Text style={[styles.muted, { marginTop: 10 }]}>All dates: {weeks.map((d) => day(d.toISOString())).join(" · ")}</Text>
      ) : null}
      <Button title="I can't make it" kind="secondary" onPress={onCantAttend} busy={busy} />
    </Card>
  );
}
