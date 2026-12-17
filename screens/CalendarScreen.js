import React, { useState } from "react";
import { Linking, Platform, Pressable, Text, View } from "react-native";
import { Ionicons } from "@expo/vector-icons";
import * as DocumentPicker from "expo-document-picker";
import { api, useLoad } from "../src/api";
import { day, isoDate, range } from "../src/format";
import { Button, Card, Empty, ErrorBanner, Field, Loading, PickerField, Screen, Section, colors, styles } from "../src/ui";
import WeekView from "../src/WeekView";

const SOURCE = { manual: "Added by you", ics: "From .ics file", google: "From Google Calendar" };

/** Your busy times: the only input the slot finder needs from you. */
export default function CalendarScreen() {
  const { data, error, loading, reload } = useLoad(async () => {
    const [events, google, meetings] = await Promise.all([api("/events"), api("/google/status"), api("/meetings")]);
    return { events, google, meetings };
  });
  const [adding, setAdding] = useState(false);
  const [message, setMessage] = useState(null);
  const [actionError, setActionError] = useState(null);

  async function remove(event) {
    setActionError(null);
    try {
      await api(`/events/${event.id}`, { method: "DELETE" });
      reload();
    } catch (e) {
      setActionError(e.message);
    }
  }

  async function importIcs() {
    setActionError(null);
    setMessage(null);
    const picked = await DocumentPicker.getDocumentAsync({ type: ["text/calendar", "*/*"], copyToCacheDirectory: true });
    if (picked.canceled) return;
    try {
      const asset = picked.assets[0];
      const text = Platform.OS === "web" ? await asset.file.text() : await (await fetch(asset.uri)).text();
      const result = await api("/events/import-ics", { method: "POST", body: text, contentType: "text/calendar" });
      setMessage(`Imported ${result.imported} upcoming busy time${result.imported === 1 ? "" : "s"} from ${asset.name}.`);
      reload();
    } catch (e) {
      setActionError(e.message);
    }
  }

  async function connectGoogle() {
    try {
      const { url } = await api("/google/connect");
      Linking.openURL(url);
    } catch (e) {
      setActionError(e.message);
    }
  }

  const events = data?.events ?? [];
  return (
    <Screen onRefresh={reload} refreshing={loading && !!data}>
      <Text style={[styles.sub, { marginBottom: 16 }]}>
        Teammates never see these titles, only which times are free.
      </Text>
      <ErrorBanner message={error} onRetry={reload} />
      <ErrorBanner message={actionError} />
      {message ? <Text style={[styles.body, { color: colors.confirmed, marginBottom: 12 }]} accessibilityRole="alert">{message}</Text> : null}

      {data ? <WeekView events={events} meetings={data.meetings} /> : <Loading />}

      {adding ? (
        <AddEvent onAdded={() => { setAdding(false); reload(); }} onCancel={() => setAdding(false)} />
      ) : (
        <View style={{ marginBottom: 24 }}>
          <Button title="Add a busy time" icon="add" onPress={() => setAdding(true)} />
        </View>
      )}

      <Section title="Upcoming busy times">
        {loading && !data ? (
          <Loading />
        ) : events.length === 0 ? (
          <Card>
            <Empty title="Nothing yet">Until you add busy times, SchedEase treats you as free all the time.</Empty>
          </Card>
        ) : (
          events.map((e) => (
            <Card key={e.id}>
              <View style={styles.row}>
                <View style={{ flex: 1 }}>
                  <Text style={styles.strong} numberOfLines={1}>{e.title}</Text>
                  <Text style={styles.muted}>
                    {day(e.startsAt)} · {range(e.startsAt, e.endsAt)} · {SOURCE[e.source]}
                  </Text>
                </View>
                <Pressable onPress={() => remove(e)} accessibilityRole="button" accessibilityLabel={`Delete ${e.title}`} style={{ padding: 10 }}>
                  <Ionicons name="trash-outline" size={20} color={colors.danger} />
                </Pressable>
              </View>
            </Card>
          ))
        )}
      </Section>
      <Section title="Import">
        <Card>
          <Text style={styles.body}>Upload a .ics file exported from Google Calendar, Outlook, Apple Calendar or your school timetable.</Text>
          <Text style={[styles.muted, { marginTop: 4 }]}>Importing again replaces the previous import.</Text>
          <Button title="Import .ics file" kind="secondary" icon="document-outline" onPress={importIcs} />
          {data?.google.enabled ? (
            <Button title="Copy busy times from Google Calendar" kind="secondary" icon="logo-google" onPress={connectGoogle} />
          ) : null}
        </Card>
      </Section>

    </Screen>
  );
}

function AddEvent({ onAdded, onCancel }) {
  const [title, setTitle] = useState("");
  const [date, setDate] = useState(isoDate(new Date()));
  const [from, setFrom] = useState("09:00");
  const [to, setTo] = useState("10:00");
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  async function add() {
    setError(null);
    const start = toDate(date, from);
    const end = toDate(date, to);
    if (!title.trim()) return setError("Give it a short name, e.g. Lecture.");
    if (!start || !end) return setError("Use a date like 2026-03-02 and times like 14:30.");
    if (end <= start) return setError("The end time must be after the start time.");
    setBusy(true);
    try {
      await api("/events", { method: "POST", body: { title: title.trim(), startsAt: start.toISOString(), endsAt: end.toISOString() } });
      setTitle("");
      onAdded();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Section title="Add a busy time">
      <Card>
        <ErrorBanner message={error} />
        <Field label="What" value={title} onChangeText={setTitle} placeholder="e.g. Lecture" maxLength={120} />
        <PickerField type="date" label="Date" value={date} onChangeText={setDate} />
        <View style={styles.row}>
          <View style={{ flex: 1, marginRight: 8 }}>
            <PickerField type="time" label="From" value={from} onChangeText={setFrom} />
          </View>
          <View style={{ flex: 1 }}>
            <PickerField type="time" label="To" value={to} onChangeText={setTo} />
          </View>
        </View>
        <Button title="Add busy time" onPress={add} busy={busy} />
        <Button title="Cancel" kind="secondary" onPress={onCancel} />
      </Card>
    </Section>
  );
}

/** "2026-03-02" + "14:30" in the device's zone, or null if either is malformed. */
function toDate(date, time) {
  const d = date.trim().match(/^(\d{4})-(\d{2})-(\d{2})$/);
  const t = time.trim().match(/^(\d{1,2}):(\d{2})$/);
  if (!d || !t || +t[1] > 23 || +t[2] > 59) return null;
  const result = new Date(+d[1], +d[2] - 1, +d[3], +t[1], +t[2]);
  return result.getDate() === +d[3] ? result : null; // rejects 2026-02-31
}
