import React from "react";
import registerNNPushToken from "native-notify";
import { NavigationContainer } from "@react-navigation/native";
import { createStackNavigator } from "@react-navigation/stack";
import LoginScreen from "./screens/LoginScreen";
import MeetingConfigurationScreen from "./screens/MeetingConfiguration";
import NewTeamScreen from "./screens/CreateTeam";
import TestPage from "./screens/Testpage";
import CommonTimeslots from "./screens/CommonTimeslots";
import SignUpScreen from "./screens/SignUpScreen";
import RescheduleMeetingScreen from "./screens/RescheduleMeetingScreen";
import MeetingList from "./screens/MeetingList";
import NotifTest from "./screens/NotifTest";
import { MeetingIdProvider } from "./MeetingIdContext";
import { UserIdProvider } from "./UserIdContext";
import ScheduleScreen from "./screens/ScheduleScreen";
import MeetingProgressScreen from "./screens/MeetingProgressScreen";
import MeetingSuccessScreen from "./screens/MeetingSuccessScreen";
import HomePage from "./screens/HomePage";
import { UserTeamIdProvider } from "./UserTeamIdContext";
import MeetingConfigurationScreen2 from "./screens/MeetingConfiguration2";

const Stack = createStackNavigator();

export default function App() {
  registerNNPushToken(20328, "REMOVED");
  return (
    <UserTeamIdProvider>
      <MeetingIdProvider>
        <UserIdProvider>
          <NavigationContainer>
            <Stack.Navigator initialRouteName="Login">
              <Stack.Screen
                name="SignUp"
                component={SignUpScreen}
                options={{ headerShown: false }}
              />
              <Stack.Screen
                name="Login"
                component={LoginScreen}
                options={{ headerShown: false }}
              />
              <Stack.Screen
                name="MeetingConfig2"
                component={MeetingConfigurationScreen2}
                options={{ headerShown: false }}
              />
              <Stack.Screen
                name="MeetingConfiguration"
                component={MeetingConfigurationScreen}
                options={{ headerShown: true, title: "Meeting Configuration" }}
              />
              <Stack.Screen
                name="CreateTeam"
                component={NewTeamScreen}
                options={{ headerShown: true, title: "CreateTeam" }}
              />
              <Stack.Screen
                name="Testpage"
                component={TestPage}
                options={{ headerShown: true, title: "Testpage" }}
              />
              <Stack.Screen
                name="CommonTimeSlots"
                component={CommonTimeslots}
                options={{ headerShown: true, title: "CommonTimeSlots" }}
              />
              <Stack.Screen
                name="MeetingProgressScreen"
                component={MeetingProgressScreen}
                options={{ headerShown: true, title: "Meeting Progress" }}
              />
              <Stack.Screen
                name="RescheduleMeeting"
                component={RescheduleMeetingScreen}
                options={{ headerShown: true, title: "RescheduleMeeting" }}
              />
              <Stack.Screen
                name="MeetingSuccessScreen"
                component={MeetingSuccessScreen}
                options={{ headerShown: true, title: "Successful!" }}
              />
              <Stack.Screen
                name="ScheduleScreen"
                component={ScheduleScreen}
                options={{ headerShown: true, title: "Calendar" }}
              />
              <Stack.Screen
                name="NotifTest"
                component={NotifTest}
                options={{ headerShown: true, title: "NotifTest" }}
              />
              <Stack.Screen
                name="MeetingList"
                component={MeetingList}
                options={{ headerShown: true, title: "Meetings" }}
              />

              <Stack.Screen
                name="HomePage"
                component={HomePage}
                options={{ headerShown: true, title: "HomePage" }}
              />

              {/* ...other screens if any */}
            </Stack.Navigator>
          </NavigationContainer>
        </UserIdProvider>
      </MeetingIdProvider>
    </UserTeamIdProvider>
  );
}
