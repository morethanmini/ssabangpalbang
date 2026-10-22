import { createContext, useContext } from 'react';

import type { LoginRequest } from '@/api/auth';

import type { AdminSession } from './types';

export interface AuthContextValue {
  session: AdminSession | null;
  /** 앱이 켜진 직후 서버에 세션을 확인하는 중인지 */
  booting: boolean;
  login: (body: LoginRequest) => Promise<AdminSession>;
  logout: () => Promise<void>;
}

export const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error('useAuth 는 AuthProvider 안에서만 쓸 수 있어요.');
  return value;
}
