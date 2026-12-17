// Seven days at a glance: your busy times in grey, confirmed meetings in green.
import React, { useState } from "react";
import { Pressable, StyleSheet, Text, View } from "react-native";
import { Ionicons } from "@expo/vector-icons";
import { day, parts, range } from "./format";
import { colors } from "./ui";

const HOUR = 34; // px per hour
const DAY_MS = 24 * 3600 * 1000;
const atMidnight = (offset) => {
  const d = new Date();
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() + offset);
};
const hours = (d) => d.getHours() + d.getMinutes() / 60;

/** Confirmed meetings repeat weekly at the same wall-clock time; list every occurrence. */
function occurrences(meetings) {
  return meetings
    .filter((m) => m.status === "CONFIRMED")
    .flatMap((m) =>
      Array.from({ length: m.repeatWeeks }, (_, week) => {
        const [start, end] = [new Date(m.startsAt), new Date(m.endsAt)];
        start.setDate(start.getDate() + 7 * week);
        end.setDate(end.getDate() + 7 * week);
        return { key: `m${m.id}-${week}`, title: m.title, start, end, meeting: true };
      })
    );
}

export default function WeekView({ events, meetings }) {
  const [page, setPage] = useState(0);
  const days = Array.from({ length: 7 }, (_, i) => atMidnight(page * 7 + i));
  const blocks = [
    ...events.map((e) => ({ key: `e${e.id}`, title: e.title, start: new Date(e.startsAt), end: new Date(e.endsAt) })),
    ...occurrences(meetings),
  ].filter((b) => b.end > days[0] && b.start < new Date(days[6].getTime() + DAY_MS));
  // 8:00 to 19:00, stretched when something falls outside it.
  const first = Math.min(8, ...blocks.map((b) => b.start.getHours()));
  const last = Math.max(19, ...blocks.map((b) => (b.end.toDateString() === b.start.toDateString() ? Math.ceil(hours(b.end)) : 24)));

  return (
    <View style={s.card}>
      <View style={s.head}>
        <Text style={s.title} accessibilityLiveRegion="polite">{day(days[0].toISOString())} – {day(days[6].toISOString())}</Text>
        <Arrow icon="chevron-back" label="Previous 7 days" disabled={page === 0} onPress={() => setPage(page - 1)} />
        <Arrow icon="chevron-forward" label="Next 7 days" onPress={() => setPage(page + 1)} />
      </View>
      <View style={s.row}>
        <View style={s.gutter} />
        {days.map((d, i) => {
          const p = parts(d.toISOString());
          return (
            <View key={p.date + p.month} style={s.dayHead}>
              <Text style={s.weekday}>{p.weekday}</Text>
              <Text style={[s.date, page === 0 && i === 0 && s.today]}>{p.date}</Text>
            </View>
          );
        })}
      </View>
      <View style={[s.row, { height: (last - first) * HOUR }]}>
        <View style={s.gutter}>
          {Array.from({ length: last - first }, (_, i) => (
            <Text key={i} style={[s.hour, { top: i * HOUR - 6 }]}>{i === 0 ? "" : String(first + i).padStart(2, "0")}</Text>
          ))}
        </View>
        {days.map((d) => (
          <View key={d.toISOString()} style={s.column}>
            {Array.from({ length: last - first }, (_, i) => <View key={i} style={s.line} />)}
            {blocks
              .filter((b) => b.end > d && b.start < new Date(d.getTime() + DAY_MS))
              .map((b) => {
                const from = b.start < d ? first : Math.max(first, hours(b.start));
                const to = b.end.toDateString() === d.toDateString() ? hours(b.end) : last;
                return (
                  <View
                    key={b.key}
                    accessible
                    accessibilityLabel={`${b.title}, ${day(b.start.toISOString())}, ${range(b.start.toISOString(), b.end.toISOString())}`}
                    style={[s.block, b.meeting && s.meeting, { top: (from - first) * HOUR + 1, height: Math.max(14, (to - from) * HOUR - 2) }]}
                  >
                    <Text style={[s.blockText, b.meeting && { color: colors.card }]} numberOfLines={Math.max(1, Math.floor(((to - from) * HOUR - 4) / 12))}>
                      {b.title}
                    </Text>
                  </View>
                );
              })}
          </View>
        ))}
      </View>
      <View style={s.legend}>
        <View style={[s.swatch, { backgroundColor: colors.busy }]} />
        <Text style={s.legendText}>Busy</Text>
        <View style={[s.swatch, { backgroundColor: colors.confirmed, marginLeft: 14 }]} />
        <Text style={s.legendText}>Confirmed meeting</Text>
      </View>
    </View>
  );
}

function Arrow({ icon, label, onPress, disabled }) {
  return (
    <Pressable onPress={onPress} disabled={disabled} accessibilityRole="button" accessibilityLabel={label} style={({ pressed }) => [s.arrow, (disabled || pressed) && { opacity: 0.35 }]}>
      <Ionicons name={icon} size={20} color={colors.ink} />
    </Pressable>
  );
}

const s = StyleSheet.create({
  card: { backgroundColor: colors.card, borderWidth: StyleSheet.hairlineWidth, borderColor: colors.line, borderRadius: 14, padding: 10, marginBottom: 12 },
  head: { flexDirection: "row", alignItems: "center", paddingLeft: 4 },
  title: { flex: 1, fontSize: 15, fontWeight: "700", color: colors.ink },
  arrow: { width: 44, height: 44, alignItems: "center", justifyContent: "center" },
  row: { flexDirection: "row" },
  gutter: { width: 22 },
  hour: { position: "absolute", right: 5, fontSize: 10, color: colors.muted, fontVariant: ["tabular-nums"] },
  dayHead: { flex: 1, alignItems: "center", paddingBottom: 6 },
  weekday: { fontSize: 10, fontWeight: "700", color: colors.muted, letterSpacing: 0.4 },
  date: { fontSize: 15, fontWeight: "700", color: colors.ink, minWidth: 26, lineHeight: 26, textAlign: "center", fontVariant: ["tabular-nums"] },
  today: { backgroundColor: colors.ink, color: colors.card, borderRadius: 13, overflow: "hidden" },
  column: { flex: 1, borderLeftWidth: StyleSheet.hairlineWidth, borderColor: colors.line },
  line: { height: HOUR, borderTopWidth: StyleSheet.hairlineWidth, borderColor: colors.line },
  block: { position: "absolute", left: 1, right: 1, borderRadius: 5, backgroundColor: colors.busy, paddingHorizontal: 3, paddingVertical: 2, overflow: "hidden" },
  meeting: { backgroundColor: colors.confirmed },
  blockText: { fontSize: 10, lineHeight: 12, fontWeight: "600", color: colors.ink },
  legend: { flexDirection: "row", alignItems: "center", paddingTop: 10, paddingLeft: 22 },
  swatch: { width: 12, height: 12, borderRadius: 3, marginRight: 6 },
  legendText: { fontSize: 12, color: colors.muted },
});
