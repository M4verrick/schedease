// Shared look: black ink on warm paper, like the original SchedEase logo.
// Hairline borders instead of shadows; one strong action colour (ink black).
import React from "react";
import {
  ActivityIndicator,
  Alert,
  Platform,
  Pressable,
  RefreshControl,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from "react-native";
import { Ionicons } from "@expo/vector-icons";
import { parts, range } from "./format";

export const colors = {
  paper: "#F7F5F0",
  card: "#FFFFFF",
  ink: "#16151A",
  muted: "#66636E",
  line: "#E3DFD6",
  busy: "#DDD8CC",
  confirmed: "#1E6B45",
  confirmedBg: "#E5F2EA",
  waiting: "#8A5300",
  waitingBg: "#FBEFD9",
  danger: "#A1261D",
  dangerBg: "#FBE6E3",
};

/** Scrollable page, centred and capped in width so it reads well on a desktop browser. */
export function Screen({ children, onRefresh, refreshing = false }) {
  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.screenContent}
      keyboardShouldPersistTaps="handled"
      refreshControl={onRefresh ? <RefreshControl refreshing={refreshing} onRefresh={onRefresh} /> : undefined}
    >
      <View style={styles.column}>{children}</View>
    </ScrollView>
  );
}

export function Title({ children, sub }) {
  return (
    <View style={styles.titleBlock}>
      <Text style={styles.title} accessibilityRole="header">
        {children}
      </Text>
      {sub ? <Text style={styles.sub}>{sub}</Text> : null}
    </View>
  );
}

export function Section({ title, children, right }) {
  return (
    <View style={styles.section}>
      <View style={styles.sectionHead}>
        <Text style={styles.sectionTitle} accessibilityRole="header">
          {title}
        </Text>
        {right}
      </View>
      {children}
    </View>
  );
}

export function Card({ children, onPress, style, accessibilityLabel }) {
  if (!onPress) return <View style={[styles.card, style]}>{children}</View>;
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="button"
      accessibilityLabel={accessibilityLabel}
      style={({ pressed }) => [styles.card, style, pressed && styles.pressed]}
    >
      {children}
    </Pressable>
  );
}

export function Button({ title, onPress, kind = "primary", busy = false, disabled = false, icon }) {
  const off = disabled || busy;
  const fg = kind === "primary" ? colors.paper : kind === "danger" ? colors.danger : colors.ink;
  return (
    <Pressable
      onPress={onPress}
      disabled={off}
      accessibilityRole="button"
      accessibilityState={{ disabled: off, busy }}
      style={({ pressed }) => [styles.button, styles[kind], off && styles.disabled, pressed && styles.pressed]}
    >
      {busy ? (
        <ActivityIndicator color={fg} />
      ) : (
        <View style={styles.row}>
          {icon ? <Ionicons name={icon} size={18} color={fg} style={{ marginRight: 8 }} /> : null}
          <Text style={[styles.buttonText, { color: fg }]}>{title}</Text>
        </View>
      )}
    </Pressable>
  );
}

// Browsers have good date and time pickers built in; phones fall back to typing.
const PICKER = { date: { placeholder: "YYYY-MM-DD", hint: "Year-month-day, e.g. 2026-03-02" }, time: { placeholder: "HH:MM" } };

/** A date or time input. `value` is "2026-03-02" or "14:30" on every platform. */
export function PickerField({ type, label, value, onChangeText }) {
  if (Platform.OS !== "web") return <Field label={label} value={value} onChangeText={onChangeText} {...PICKER[type]} />;
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      {React.createElement("input", {
        type,
        value,
        "aria-label": label,
        onChange: (e) => onChangeText(e.target.value),
        style: { ...StyleSheet.flatten(styles.input), borderStyle: "solid", paddingTop: 0, paddingBottom: 0, width: "100%", boxSizing: "border-box", fontFamily: "inherit", colorScheme: "light" },
      })}
    </View>
  );
}

export function Field({ label, hint, ...input }) {
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput
        style={styles.input}
        placeholderTextColor="#9C98A3"
        accessibilityLabel={label}
        autoCorrect={false}
        {...input}
      />
      {hint ? <Text style={styles.hint}>{hint}</Text> : null}
    </View>
  );
}

/** A choice from a small set, e.g. "30 min". */
export function Chip({ label, selected, onPress }) {
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      style={({ pressed }) => [styles.chip, selected && styles.chipOn, pressed && styles.pressed]}
    >
      <Text style={[styles.chipText, selected && styles.chipTextOn]}>{label}</Text>
    </Pressable>
  );
}

export function ErrorBanner({ message, onRetry }) {
  if (!message) return null;
  return (
    <View style={styles.error} accessibilityRole="alert">
      <Text style={styles.errorText}>{message}</Text>
      {onRetry ? (
        <Pressable onPress={onRetry} accessibilityRole="button">
          <Text style={styles.retry}>Try again</Text>
        </Pressable>
      ) : null}
    </View>
  );
}

export function Loading() {
  return (
    <View style={styles.loading}>
      <ActivityIndicator color={colors.ink} accessibilityLabel="Loading" />
    </View>
  );
}

export function Empty({ icon = "calendar-clear-outline", title, children }) {
  return (
    <View style={styles.empty}>
      <Ionicons name={icon} size={28} color={colors.muted} />
      <Text style={styles.emptyTitle}>{title}</Text>
      {children ? <Text style={styles.emptyText}>{children}</Text> : null}
    </View>
  );
}

const STATUS = {
  VOTING: { label: "Voting", fg: colors.waiting, bg: colors.waitingBg },
  AWAITING: { label: "Needs your vote", fg: colors.waiting, bg: colors.waitingBg },
  CONFIRMED: { label: "Confirmed", fg: colors.confirmed, bg: colors.confirmedBg },
  NO_COMMON_TIME: { label: "No common time", fg: colors.danger, bg: colors.dangerBg },
};

export function StatusPill({ status }) {
  const s = STATUS[status] ?? STATUS.VOTING;
  return (
    <View style={[styles.pill, { backgroundColor: s.bg }]}>
      <Text style={[styles.pillText, { color: s.fg }]}>{s.label}</Text>
    </View>
  );
}

/** The tear-off calendar page from the logo: weekday, big date, month. */
export function DateBlock({ iso, size = "small" }) {
  const p = parts(iso);
  const big = size === "large";
  return (
    <View style={[styles.dateBlock, big && styles.dateBlockLarge]} accessible={false}>
      <Text style={styles.dateWeekday}>{p.weekday}</Text>
      <Text style={[styles.dateNumber, big && { fontSize: 34, lineHeight: 38 }]}>{p.date}</Text>
      <Text style={styles.dateMonth}>{p.month}</Text>
    </View>
  );
}

/** One meeting in a list: date block when confirmed, status otherwise. */
export function MeetingRow({ meeting, onPress }) {
  const confirmed = meeting.status === "CONFIRMED";
  const status = meeting.awaitingMyVote ? "AWAITING" : meeting.status;
  return (
    <Card onPress={onPress} accessibilityLabel={`${meeting.title}, ${meeting.teamName}`}>
      <View style={styles.row}>
        {confirmed ? (
          <DateBlock iso={meeting.startsAt} />
        ) : (
          <View style={[styles.dateBlock, styles.dateBlockPending]}>
            {meeting.status === "NO_COMMON_TIME" ? (
              <Ionicons name="alert-circle-outline" size={22} color={colors.muted} />
            ) : (
              <>
                <Text style={styles.dateNumber}>{meeting.responded}/{meeting.members}</Text>
                <Text style={styles.dateWeekday}>VOTED</Text>
              </>
            )}
          </View>
        )}
        <View style={{ flex: 1 }}>
          <Text style={styles.strong} numberOfLines={1}>{meeting.title}</Text>
          <Text style={styles.muted} numberOfLines={2}>
            {meeting.teamName}
            {confirmed ? ` · ${range(meeting.startsAt, meeting.endsAt)}` : ""}
            {confirmed && meeting.repeatWeeks > 1 ? ` · weekly × ${meeting.repeatWeeks}` : ""}
          </Text>
          {confirmed ? null : <View style={{ marginTop: 6 }}><StatusPill status={status} /></View>}
        </View>
        <Ionicons name="chevron-forward" size={18} color={colors.muted} />
      </View>
    </Card>
  );
}

/** Yes/no question that works on the web too (React Native's Alert does nothing there). */
export function confirm(title, message, yesLabel = "OK") {
  if (Platform.OS === "web") return Promise.resolve(window.confirm(`${title}\n\n${message}`));
  return new Promise((resolve) =>
    Alert.alert(title, message, [
      { text: "Cancel", style: "cancel", onPress: () => resolve(false) },
      { text: yesLabel, style: "destructive", onPress: () => resolve(true) },
    ])
  );
}

export const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.paper },
  screenContent: { padding: 16, paddingBottom: 48 },
  column: { width: "100%", maxWidth: 560, alignSelf: "center" },
  row: { flexDirection: "row", alignItems: "center" },
  titleBlock: { marginTop: 8, marginBottom: 20 },
  title: { fontSize: 28, fontWeight: "800", color: colors.ink, letterSpacing: -0.5 },
  sub: { fontSize: 15, color: colors.muted, marginTop: 4, lineHeight: 21 },
  section: { marginTop: 8, marginBottom: 24 },
  sectionHead: { flexDirection: "row", justifyContent: "space-between", alignItems: "center", marginBottom: 8 },
  sectionTitle: { fontSize: 13, fontWeight: "700", color: colors.muted, textTransform: "uppercase", letterSpacing: 0.8 },
  card: {
    backgroundColor: colors.card,
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: colors.line,
    borderRadius: 14,
    padding: 14,
    marginBottom: 10,
  },
  pressed: { opacity: 0.7 },
  button: { minHeight: 48, borderRadius: 12, paddingHorizontal: 18, alignItems: "center", justifyContent: "center", marginTop: 8 },
  primary: { backgroundColor: colors.ink },
  secondary: { backgroundColor: colors.card, borderWidth: 1, borderColor: colors.ink },
  danger: { backgroundColor: colors.card, borderWidth: 1, borderColor: colors.danger },
  disabled: { opacity: 0.45 },
  buttonText: { fontSize: 16, fontWeight: "700" },
  field: { marginBottom: 14 },
  label: { fontSize: 14, fontWeight: "600", color: colors.ink, marginBottom: 6 },
  input: {
    minHeight: 48,
    borderWidth: 1,
    borderColor: colors.line,
    borderRadius: 12,
    paddingHorizontal: 14,
    fontSize: 16,
    color: colors.ink,
    backgroundColor: colors.card,
  },
  hint: { fontSize: 13, color: colors.muted, marginTop: 4 },
  chip: {
    minHeight: 40,
    paddingHorizontal: 14,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.line,
    backgroundColor: colors.card,
    justifyContent: "center",
    marginRight: 8,
    marginBottom: 8,
  },
  chipOn: { backgroundColor: colors.ink, borderColor: colors.ink },
  chipText: { fontSize: 15, color: colors.ink, fontWeight: "600" },
  chipTextOn: { color: colors.paper },
  chips: { flexDirection: "row", flexWrap: "wrap" },
  error: { backgroundColor: colors.dangerBg, borderRadius: 12, padding: 12, marginBottom: 14 },
  errorText: { color: colors.danger, fontSize: 15, lineHeight: 21 },
  retry: { color: colors.danger, fontWeight: "700", marginTop: 6, textDecorationLine: "underline" },
  loading: { paddingVertical: 48, alignItems: "center" },
  empty: { alignItems: "center", paddingVertical: 28, paddingHorizontal: 16 },
  emptyTitle: { fontSize: 17, fontWeight: "700", color: colors.ink, marginTop: 8, textAlign: "center" },
  emptyText: { fontSize: 15, color: colors.muted, marginTop: 6, textAlign: "center", lineHeight: 21 },
  pill: { alignSelf: "flex-start", borderRadius: 10, paddingHorizontal: 8, paddingVertical: 3 },
  pillText: { fontSize: 12, fontWeight: "700" },
  dateBlock: {
    width: 52,
    borderRadius: 10,
    borderWidth: 1.5,
    borderColor: colors.ink,
    alignItems: "center",
    paddingVertical: 4,
    marginRight: 14,
    backgroundColor: colors.card,
  },
  dateBlockPending: { borderStyle: "dashed", borderColor: colors.muted, height: 64, justifyContent: "center" },
  dateBlockLarge: { width: 76, paddingVertical: 8 },
  dateWeekday: { fontSize: 10, fontWeight: "800", color: colors.muted, letterSpacing: 0.6 },
  dateNumber: { fontSize: 22, lineHeight: 26, fontWeight: "800", color: colors.ink, fontVariant: ["tabular-nums"] },
  dateMonth: { fontSize: 10, fontWeight: "800", color: colors.ink, letterSpacing: 0.6 },
  strong: { fontSize: 17, fontWeight: "700", color: colors.ink },
  body: { fontSize: 15, color: colors.ink, lineHeight: 21 },
  muted: { fontSize: 14, color: colors.muted, lineHeight: 20 },
  link: { fontSize: 15, fontWeight: "700", color: colors.ink, textDecorationLine: "underline" },
});
