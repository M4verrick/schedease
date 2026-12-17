import React, { useState } from "react";
import { Image, Pressable, Text, View } from "react-native";
import { api } from "../src/api";
import { Button, ErrorBanner, Field, Screen, styles } from "../src/ui";
import { useSession } from "../src/session";

export default function LoginScreen({ navigation }) {
  const { signIn, invite } = useSession();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  async function logIn() {
    setError(null);
    if (!email.trim() || !password) return setError("Enter your email and password.");
    setBusy(true);
    try {
      await signIn(await api("/auth/login", { method: "POST", body: { email: email.trim(), password } }));
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  }

  return (
    <Screen>
      <View style={{ alignItems: "center", marginTop: 48, marginBottom: 12 }}>
        <Image
          source={require("../assets/Logo.png")}
          style={{ width: 260, height: 78 }}
          resizeMode="contain"
          accessibilityLabel="Schedule Ease"
        />
        <Text style={[styles.sub, { textAlign: "center", marginBottom: 28 }]}>
          Find a time your whole project group can make.
        </Text>
      </View>
      {invite ? (
        <Text style={[styles.body, { marginBottom: 16 }]}>You have a team invite. Log in or create an account to join.</Text>
      ) : null}
      <ErrorBanner message={error} />
      <Field label="Email" value={email} onChangeText={setEmail} keyboardType="email-address" autoCapitalize="none" autoComplete="email" textContentType="emailAddress" />
      <Field label="Password" value={password} onChangeText={setPassword} secureTextEntry autoComplete="current-password" textContentType="password" onSubmitEditing={logIn} />
      <Button title="Log in" onPress={logIn} busy={busy} />
      <Pressable onPress={() => navigation.navigate("SignUp")} accessibilityRole="link" style={{ alignSelf: "center", padding: 14 }}>
        <Text style={styles.body}>
          New here? <Text style={styles.link}>Create an account</Text>
        </Text>
      </Pressable>
      {process.env.EXPO_PUBLIC_SHOW_DEMO_LOGIN === "true" ? (
        <Text style={[styles.muted, { textAlign: "center", marginTop: 12 }]}>
          Demo account: ava@example.test / schedease-demo
        </Text>
      ) : null}
    </Screen>
  );
}
