import React, { useState } from "react";
import { Text } from "react-native";
import { api } from "../src/api";
import { deviceTimeZone } from "../src/format";
import { Button, ErrorBanner, Field, Screen, Title, styles } from "../src/ui";
import { useSession } from "../src/session";

export default function SignUpScreen() {
  const { signIn } = useSession();
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const timeZone = deviceTimeZone();

  async function create() {
    setError(null);
    if (!name.trim() || !email.trim()) return setError("Enter your name and email.");
    if (password.length < 8) return setError("Use at least 8 characters for your password.");
    setBusy(true);
    try {
      await signIn(await api("/auth/signup", { method: "POST", body: { name: name.trim(), email: email.trim(), password, timeZone } }));
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  }

  return (
    <Screen>
      <Title sub="Your teammates see your name, never your calendar entries.">Create your account</Title>
      <ErrorBanner message={error} />
      <Field label="Name" value={name} onChangeText={setName} autoComplete="name" textContentType="name" />
      <Field label="Email" value={email} onChangeText={setEmail} keyboardType="email-address" autoCapitalize="none" autoComplete="email" textContentType="emailAddress" />
      <Field label="Password" value={password} onChangeText={setPassword} secureTextEntry autoComplete="new-password" textContentType="newPassword" hint="At least 8 characters." onSubmitEditing={create} />
      <Text style={[styles.muted, { marginBottom: 8 }]}>Time zone: {timeZone}</Text>
      <Button title="Create account" onPress={create} busy={busy} />
    </Screen>
  );
}
