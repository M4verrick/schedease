import React, { useState } from "react";
import { Pressable, Switch, Text, View } from "react-native";
import { Ionicons } from "@expo/vector-icons";
import { api } from "../src/api";
import { day, deviceTimeZone, isoDate } from "../src/format";
import { Button, Card, Chip, ErrorBanner, Field, Screen, Section, Title, colors, styles } from "../src/ui";

const WINDOWS = [
  { label: "Next 7 days", days: 7 },
  { label: "Next 2 weeks", days: 14 },
  { label: "Next 4 weeks", days: 28 },
];
const DURATIONS = [30, 60, 90, 120];
const REPEATS = [
  { label: "Once", weeks: 1 },
  { label: "Weekly × 4", weeks: 4 },
  { label: "Weekly × 8", weeks: 8 },
  { label: "Weekly × 13", weeks: 13 },
];

const toText = (minutes) => `${String(Math.floor(minutes / 60)).padStart(2, "0")}:${String(minutes % 60).padStart(2, "0")}`;

export default function NewMeetingScreen({ route, navigation }) {
  const { teamId, teamName } = route.params;
  const [title, setTitle] = useState("");
  const [windowDays, setWindowDays] = useState(7);
  const [from, setFrom] = useState(9 * 60);
  const [to, setTo] = useState(17 * 60);
  const [weekdaysOnly, setWeekdaysOnly] = useState(true);
  const [duration, setDuration] = useState(60);
  const [repeatWeeks, setRepeatWeeks] = useState(1);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  const firstDay = new Date();
  const lastDay = new Date(Date.now() + (windowDays - 1) * 24 * 3600 * 1000);
  const timeZone = deviceTimeZone();

  async function findTimes() {
    setError(null);
    if (!title.trim()) return setError("Give the meeting a name.");
    if (to - from < duration) return setError("The daily hours are shorter than the meeting.");
    setBusy(true);
    try {
      const meeting = await api(`/teams/${teamId}/meetings`, {
        method: "POST",
        body: {
          title: title.trim(),
          firstDay: isoDate(firstDay),
          lastDay: isoDate(lastDay),
          dayStart: toText(from),
          dayEnd: toText(to),
          timeZone,
          weekdaysOnly,
          durationMinutes: duration,
          repeatWeeks,
        },
      });
      navigation.replace("Meeting", { id: meeting.id });
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  }

  return (
    <Screen>
      <Title sub={`For ${teamName}. SchedEase only suggests times when every member is free.`}>Find a meeting time</Title>
      <Field label="What's it for?" value={title} onChangeText={setTitle} placeholder="e.g. Sprint planning" maxLength={100} />

      <Section title="When">
        <Card>
          <View style={styles.chips}>
            {WINDOWS.map((w) => (
              <Chip key={w.days} label={w.label} selected={windowDays === w.days} onPress={() => setWindowDays(w.days)} />
            ))}
          </View>
          <Text style={styles.muted}>
            {day(firstDay.toISOString())} to {day(lastDay.toISOString())}
          </Text>
          <View style={[styles.row, { justifyContent: "space-between", marginTop: 12 }]}>
            <Text style={styles.body}>Weekdays only</Text>
            <Switch value={weekdaysOnly} onValueChange={setWeekdaysOnly} accessibilityLabel="Weekdays only" trackColor={{ true: colors.ink }} thumbColor={colors.card} activeThumbColor={colors.card} />
          </View>
        </Card>
      </Section>

      <Section title="Between">
        <Card>
          <Stepper label="Earliest start" value={from} onChange={setFrom} min={0} max={to - 30} />
          <Stepper label="Latest finish" value={to} onChange={setTo} min={from + 30} max={24 * 60 - 30} />
          <Text style={styles.muted}>Times are in {timeZone}.</Text>
        </Card>
      </Section>

      <Section title="How long">
        <View style={styles.chips}>
          {DURATIONS.map((d) => (
            <Chip key={d} label={`${d} min`} selected={duration === d} onPress={() => setDuration(d)} />
          ))}
        </View>
      </Section>

      <Section title="Repeat">
        <View style={styles.chips}>
          {REPEATS.map((r) => (
            <Chip key={r.weeks} label={r.label} selected={repeatWeeks === r.weeks} onPress={() => setRepeatWeeks(r.weeks)} />
          ))}
        </View>
        {repeatWeeks > 1 ? <Text style={styles.muted}>Only times that are free in every one of those weeks are suggested.</Text> : null}
      </Section>

      <ErrorBanner message={error} />
      <Button title="Find times" icon="search" onPress={findTimes} busy={busy} />
    </Screen>
  );
}

/** A time picker that works the same on web, iOS and Android: minus / value / plus in 30-minute steps. */
function Stepper({ label, value, onChange, min, max }) {
  const step = (delta) => onChange(Math.min(max, Math.max(min, value + delta)));
  return (
    <View style={[styles.row, { justifyContent: "space-between", marginBottom: 10 }]}>
      <Text style={styles.body}>{label}</Text>
      <View style={styles.row}>
        <StepButton icon="remove" label={`Earlier ${label.toLowerCase()}`} onPress={() => step(-30)} disabled={value <= min} />
        <Text style={[styles.strong, { width: 64, textAlign: "center", fontVariant: ["tabular-nums"] }]} accessibilityLiveRegion="polite">
          {toText(value)}
        </Text>
        <StepButton icon="add" label={`Later ${label.toLowerCase()}`} onPress={() => step(30)} disabled={value >= max} />
      </View>
    </View>
  );
}

function StepButton({ icon, label, onPress, disabled }) {
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityLabel={label}
      style={({ pressed }) => [
        { width: 44, height: 44, borderRadius: 22, borderWidth: 1, borderColor: colors.line, alignItems: "center", justifyContent: "center", backgroundColor: colors.card },
        disabled && { opacity: 0.35 },
        pressed && { opacity: 0.6 },
      ]}
    >
      <Ionicons name={icon} size={20} color={colors.ink} />
    </Pressable>
  );
}
