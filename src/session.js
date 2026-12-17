import { createContext, useContext } from "react";

/** { user, unread, refreshUnread, invite, clearInvite, signIn(session), signOut() } — provided by App.js */
export const Session = createContext(null);
export const useSession = () => useContext(Session);
