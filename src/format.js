// Dates are shown in the device's own time zone; the API sends ISO instants.
export const time = (iso) =>
  new Date(iso).toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit", hour12: false });

export const day = (iso) =>
  new Date(iso).toLocaleDateString("en-GB", { weekday: "short", day: "numeric", month: "short" });

export const dayAndTime = (iso) => `${day(iso)}, ${time(iso)}`;

export const range = (startIso, endIso) => `${time(startIso)}–${time(endIso)}`;

/** Pieces for the tear-off calendar block: { weekday: "TUE", date: "3", month: "MAR" }. */
export function parts(iso) {
  const d = new Date(iso);
  return {
    weekday: d.toLocaleDateString("en-GB", { weekday: "short" }).toUpperCase(),
    date: String(d.getDate()),
    month: d.toLocaleDateString("en-GB", { month: "short" }).toUpperCase(),
  };
}

/** Local calendar date as YYYY-MM-DD (not UTC, which can be a different day). */
export function isoDate(d) {
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

export const deviceTimeZone = () => Intl.DateTimeFormat().resolvedOptions().timeZone ?? "UTC";

export function rulesSummary(m) {
  const days = m.weekdaysOnly ? "weekdays" : "any day";
  const repeat = m.repeatWeeks > 1 ? ` · weekly × ${m.repeatWeeks}` : "";
  return `${m.durationMinutes} min · ${days} ${m.dayStart.slice(0, 5)}–${m.dayEnd.slice(0, 5)}${repeat}`;
}
