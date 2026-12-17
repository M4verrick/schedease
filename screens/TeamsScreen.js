import React, { useState } from "react";
import { Text, View } from "react-native";
import { Ionicons } from "@expo/vector-icons";
import { api, useLoad } from "../src/api";
import { Button, Card, Empty, ErrorBanner, Field, Loading, Screen, Section, colors, styles } from "../src/ui";

export default function TeamsScreen({ navigation }) {
  const { data: teams, error, loading, reload } = useLoad(() => api("/teams"));
  const [name, setName] = useState("");
  const [code, setCode] = useState("");
  const [formError, setFormError] = useState(null);
  const [busy, setBusy] = useState(null);

  async function submit(kind) {
    setFormError(null);
    setBusy(kind);
    try {
      const team =
        kind === "create"
          ? await api("/teams", { method: "POST", body: { name: name.trim() } })
          : await api("/teams/join", { method: "POST", body: { inviteCode: inviteCode(code) } });
      setName("");
      setCode("");
      navigation.navigate("Team", { id: team.id });
    } catch (e) {
      setFormError(e.message === "Invite not found" ? "No team has that invite code." : e.message);
    } finally {
      setBusy(null);
    }
  }

  return (
    <Screen onRefresh={reload} refreshing={loading && !!teams}>
      <ErrorBanner message={error} onRetry={reload} />
      <Section title="Your teams">
        {loading && !teams ? (
          <Loading />
        ) : teams?.length === 0 ? (
          <Card>
            <Empty icon="people-outline" title="No teams yet">
              Create one for your project group, or join with an invite code from a teammate.
            </Empty>
          </Card>
        ) : (
          teams?.map((t) => (
            <Card key={t.id} onPress={() => navigation.navigate("Team", { id: t.id })} accessibilityLabel={`${t.name}, ${t.memberCount} members`}>
              <View style={styles.row}>
                <View style={{ flex: 1 }}>
                  <Text style={styles.strong}>{t.name}</Text>
                  <Text style={styles.muted}>
                    {t.memberCount} member{t.memberCount === 1 ? "" : "s"}
                  </Text>
                </View>
                <Ionicons name="chevron-forward" size={18} color={colors.muted} />
              </View>
            </Card>
          ))
        )}
      </Section>

      <ErrorBanner message={formError} />
      <Section title="New team">
        <Card>
          <Field label="Team name" value={name} onChangeText={setName} placeholder="e.g. CS206 G4" maxLength={80} />
          <Button title="Create team" onPress={() => submit("create")} busy={busy === "create"} disabled={!name.trim()} />
        </Card>
      </Section>
      <Section title="Join a team">
        <Card>
          <Field label="Invite code or link" value={code} onChangeText={setCode} autoCapitalize="none" placeholder="Paste what your teammate sent" />
          <Button title="Join" kind="secondary" onPress={() => submit("join")} busy={busy === "join"} disabled={!code.trim()} />
        </Card>
      </Section>
    </Screen>
  );
}

/** Accepts either the bare code or the whole invite link. */
function inviteCode(text) {
  const match = text.match(/[?&]invite=([^&\s]+)/);
  return (match ? match[1] : text).trim();
}
