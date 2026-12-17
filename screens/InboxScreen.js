import React, { useEffect } from "react";
import { Text, View } from "react-native";
import { api, useLoad } from "../src/api";
import { dayAndTime } from "../src/format";
import { useSession } from "../src/session";
import { Card, Empty, ErrorBanner, Loading, Screen, colors, styles } from "../src/ui";

export default function InboxScreen({ navigation }) {
  const { refreshUnread } = useSession();
  const { data, error, loading, reload } = useLoad(() => api("/notifications"));

  // Opening the inbox counts as reading it; the list keeps showing what was new.
  useEffect(() => {
    if (data?.some((n) => !n.read)) api("/notifications/read-all", { method: "POST" }).then(refreshUnread, () => {});
  }, [data, refreshUnread]);

  return (
    <Screen onRefresh={reload} refreshing={loading && !!data}>
      <ErrorBanner message={error} onRetry={reload} />
      {loading && !data ? (
        <Loading />
      ) : data?.length === 0 ? (
        <Empty icon="notifications-outline" title="No notifications">
          You'll hear here when a meeting needs your vote, gets confirmed or has to move.
        </Empty>
      ) : (
        data?.map((n) => (
          <Card
            key={n.id}
            onPress={n.meetingId ? () => navigation.navigate("Meeting", { id: n.meetingId }) : undefined}
            accessibilityLabel={n.message}
          >
            <View style={styles.row}>
              <View
                style={{ width: 8, height: 8, borderRadius: 4, marginRight: 10, backgroundColor: n.read ? "transparent" : colors.waiting }}
                accessibilityLabel={n.read ? undefined : "New"}
              />
              <View style={{ flex: 1 }}>
                <Text style={[styles.body, !n.read && { fontWeight: "700" }]}>{n.message}</Text>
                <Text style={styles.muted}>{dayAndTime(n.createdAt)}</Text>
              </View>
            </View>
          </Card>
        ))
      )}
    </Screen>
  );
}
