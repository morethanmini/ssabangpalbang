/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** mock: 개발용 가짜 로그인, server(기본): 실제 관리자 인증 API */
  readonly VITE_ADMIN_AUTH_MODE?: 'mock' | 'server';
  readonly VITE_DEV_API_TARGET?: string;
  /** 카카오 앱 JavaScript 키(등록 화면 지도 장소 검색). 비우면 지도 검색 없이 기존 등록 화면 */
  readonly VITE_KAKAO_MAP_APP_KEY?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
