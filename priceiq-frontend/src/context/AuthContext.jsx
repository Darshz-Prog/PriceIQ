import { createContext, useContext, useEffect, useMemo, useState } from "react";
import {
  apiRoutes,
  clearSession,
  getRefreshToken,
  getSession,
  saveSession,
} from "../api/client";

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(getSession);

  useEffect(() => {
    const expire = () => setUser(null);
    window.addEventListener("priceiq:session-expired", expire);
    return () => window.removeEventListener("priceiq:session-expired", expire);
  }, []);

  const signIn = (auth) => {
    saveSession(auth);
    setUser(getSession());
  };

  const signOut = () => {
    const refreshToken = getRefreshToken();
    if (refreshToken) apiRoutes.logout(refreshToken).catch(() => {});
    clearSession();
    setUser(null);
  };

  const value = useMemo(() => ({ user, signIn, signOut }), [user]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export const useAuth = () => useContext(AuthContext);
