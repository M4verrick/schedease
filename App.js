import React, { useCallback, useEffect, useState } from "react";
import { Linking, Platform, Pressable, Text, useWindowDimensions } from "react-native";
import { NavigationContainer, DefaultTheme } from "@react-navigation/native";
import { createNativeStackNavigator } from "@react-navigation/native-stack";
import { createBottomTabNavigator } from "@react-navigation/bottom-tabs";
import { SafeAreaProvider } from "react-native-safe-area-context";
import { StatusBar } from "expo-status-bar";
import { Ionicons } from "@expo/vector-icons";

import { api, setSessionExpiredHandler, tokenStore } from "./src/api";
import { colors, Loading } from "./src/ui";
import { Session, useSession } from "./src/session";
import LoginScreen from "./screens/LoginScreen";
import SignUpScreen from "./screens/SignUpScreen";
import HomeScreen from "./screens/HomeScreen";
import TeamsScreen from "./screens/TeamsScreen";
import TeamScreen from "./screens/TeamScreen";
import NewMeetingScreen from "./screens/NewMeetingScreen";
import MeetingScreen from "./screens/MeetingScreen";
import CalendarScreen from "./screens/CalendarScreen";
import InboxScreen from "./screens/InboxScreen";

const Stack = createNativeStackNavigator();
const Tabs = createBottomTabNavigator();

const theme = {
  ...DefaultTheme,
  colors: { ...DefaultTheme.colors, background: colors.paper, primary: colors.ink, card: colors.card, border: colors.line },
};
const header = {
  headerStyle: { backgroundColor: colors.paper },
  headerShadowVisible: false,
  headerTintColor: colors.ink,
  headerTitleStyle: { fontWeight: "700" },
};

const TAB_ICONS = { Home: "home", Teams: "people", Calendar: "calendar", Inbox: "notifications" };

function MainTabs() {
  const { unread, signOut } = useSession();
  const wide = useWindowDimensions().width >= 900; // tabs become a side bar on a desktop
  return (
    <Tabs.Navigator
      screenOptions={({ route }) => ({
        ...header,
        tabBarPosition: wide ? "left" : "bottom",
        tabBarVariant: wide ? "material" : "uikit",
        tabBarStyle: wide ? { backgroundColor: colors.card, borderColor: colors.line, width: 220, minWidth: 220 } : { backgroundColor: colors.card, borderColor: colors.line },
        tabBarActiveTintColor: colors.ink,
        tabBarInactiveTintColor: colors.muted,
        tabBarStyle: { backgroundColor: colors.card, borderTopColor: colors.line },
        tabBarIcon: ({ color, focused, size }) => (
          <Ionicons name={TAB_ICONS[route.name] + (focused ? "" : "-outline")} color={color} size={size} />
        ),
      })}
    >
      <Tabs.Screen
        name="Home"
        component={HomeScreen}
        options={{
          title: "SchedEase",
          tabBarLabel: "Home",
          headerRight: () => (
            <Pressable onPress={signOut} accessibilityRole="button" style={{ paddingHorizontal: 16, paddingVertical: 10 }}>
              <Text style={{ color: colors.ink, fontWeight: "600" }}>Log out</Text>
            </Pressable>
          ),
        }}
      />
      <Tabs.Screen name="Teams" component={TeamsScreen} />
      <Tabs.Screen name="Calendar" component={CalendarScreen} options={{ title: "My calendar", tabBarLabel: "Calendar" }} />
      <Tabs.Screen name="Inbox" component={InboxScreen} options={{ tabBarBadge: unread > 0 ? unread : undefined }} />
    </Tabs.Navigator>
  );
}

/** Reads ?invite=CODE from the link that opened the app (web address or schedease:// link). */
async function inviteFromLaunchLink() {
  const url = await Linking.getInitialURL();
  try {
    return url ? new URL(url).searchParams.get("invite") : null;
  } catch {
    return null;
  }
}

export default function App() {
  const [user, setUser] = useState(undefined); // undefined while a saved session is checked
  const [unread, setUnread] = useState(0);
  const [invite, setInvite] = useState(null);

  const signIn = useCallback(async (session) => {
    await tokenStore.save(session.token);
    setUser(session.user);
  }, []);

  const signOut = useCallback(async () => {
    await api("/auth/logout", { method: "POST" }).catch(() => {});
    await tokenStore.clear();
    setUser(null);
  }, []);

  const refreshUnread = useCallback(async () => {
    const list = await api("/notifications").catch(() => []);
    setUnread(list.filter((n) => !n.read).length);
  }, []);

  const clearInvite = useCallback(() => {
    setInvite(null);
    if (Platform.OS === "web") window.history.replaceState(null, "", "/");
  }, []);

  useEffect(() => {
    setSessionExpiredHandler(async () => {
      await tokenStore.clear();
      setUser(null);
    });
    inviteFromLaunchLink().then(setInvite);
    tokenStore
      .load()
      .then((token) => (token ? api("/me") : null))
      .then(setUser)
      .catch(() => setUser(null));
  }, []);

  // Check for new notifications every 30 seconds while logged in (no push service needed).
  useEffect(() => {
    if (!user) return;
    refreshUnread();
    const timer = setInterval(refreshUnread, 30000);
    return () => clearInterval(timer);
  }, [user, refreshUnread]);

  if (user === undefined) return <Loading />;

  return (
    <SafeAreaProvider>
      <Session.Provider value={{ user, unread, refreshUnread, invite, clearInvite, signIn, signOut }}>
        <NavigationContainer theme={theme} documentTitle={{ formatter: (o, r) => `${o?.title ?? r?.name ?? "SchedEase"} · SchedEase` }}>
          <StatusBar style="dark" />
          <Stack.Navigator screenOptions={header}>
            {user ? (
              <>
                <Stack.Screen name="Main" component={MainTabs} options={{ headerShown: false }} />
                <Stack.Screen name="Team" component={TeamScreen} options={{ title: "Team" }} />
                <Stack.Screen name="NewMeeting" component={NewMeetingScreen} options={{ title: "Find a time" }} />
                <Stack.Screen name="Meeting" component={MeetingScreen} options={{ title: "Meeting" }} />
              </>
            ) : (
              <>
                <Stack.Screen name="Login" component={LoginScreen} options={{ headerShown: false }} />
                <Stack.Screen name="SignUp" component={SignUpScreen} options={{ title: "Create account" }} />
              </>
            )}
          </Stack.Navigator>
        </NavigationContainer>
      </Session.Provider>
    </SafeAreaProvider>
  );
}
