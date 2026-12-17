// Talks to the SchedEase API. The address comes from EXPO_PUBLIC_API_URL (see .env.example).
import { useCallback, useState } from "react";
import { Platform } from "react-native";
import { useFocusEffect } from "@react-navigation/native";
import * as SecureStore from "expo-secure-store";

export const API_URL = process.env.EXPO_PUBLIC_API_URL ?? "http://localhost:8090";
export const WEB_URL = process.env.EXPO_PUBLIC_WEB_URL ?? "http://localhost:8091";

let token = null;
let onSessionExpired = () => {};

export function setSessionExpiredHandler(handler) {
  onSessionExpired = handler;
}

// The session token lives in the device keychain on iOS/Android and in localStorage on the web.
const TOKEN_KEY = "schedease.token";
export const tokenStore = {
  async load() {
    token = Platform.OS === "web" ? localStorage.getItem(TOKEN_KEY) : await SecureStore.getItemAsync(TOKEN_KEY);
    return token;
  },
  async save(value) {
    token = value;
    if (Platform.OS === "web") localStorage.setItem(TOKEN_KEY, value);
    else await SecureStore.setItemAsync(TOKEN_KEY, value);
  },
  async clear() {
    token = null;
    if (Platform.OS === "web") localStorage.removeItem(TOKEN_KEY);
    else await SecureStore.deleteItemAsync(TOKEN_KEY);
  },
};

/** Calls the API and returns the parsed JSON, or throws an Error with a message fit to show. */
export async function api(path, { method = "GET", body, contentType = "application/json" } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = contentType;
  let res;
  try {
    res = await fetch(`${API_URL}/api${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : typeof body === "string" ? body : JSON.stringify(body),
    });
  } catch {
    throw new Error("Can't reach SchedEase. Check your connection and try again.");
  }
  if (res.status === 401 && token) onSessionExpired();
  if (res.status === 204) return null;
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error(data?.error ?? `Something went wrong (${res.status})`);
  return data;
}

/** Loads data whenever the screen comes into focus. Returns { data, error, loading, reload }. */
export function useLoad(load, deps = []) {
  const [state, setState] = useState({ data: null, error: null, loading: true });
  const reload = useCallback(async () => {
    setState((s) => ({ ...s, loading: true, error: null }));
    try {
      setState({ data: await load(), error: null, loading: false });
    } catch (e) {
      setState((s) => ({ ...s, error: e.message, loading: false }));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  useFocusEffect(
    useCallback(() => {
      reload();
    }, [reload])
  );
  return { ...state, reload };
}
