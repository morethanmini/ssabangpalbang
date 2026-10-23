/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** mock: 개발용 가짜 로그인, server(기본): 실제 관리자 인증 API */
  readonly VITE_ADMIN_AUTH_MODE?: 'mock' | 'server';
  readonly VITE_DEV_API_TARGET?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
