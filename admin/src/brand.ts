/**
 * 싸방팔방 브랜드 색. 앱(frontend/src/constants/colors.ts)과 같은 값을 씁니다.
 * 화면에서 색을 하드코딩하지 말고 여기서 가져다 쓰세요. 앱 색이 바뀌면 여기도 같이 바꿉니다.
 */
export const BRAND = {
  primary: '#13B26E',
  primaryHover: '#0F9A5E',
  darkGreen: '#10271E',
  mint: '#DDF6E9', // 앱 로그인·가입 버튼 배경
  softGreen: '#EDF7F0', // 선택된 메뉴·아이콘 타일 배경
  loginGradientTop: '#E5F7ED', // 앱 로그인 화면 상단 그라데이션
  text: '#1F2937',
  label: '#374151',
  muted: '#98A39C',
  placeholder: '#AEBAB2',
  surface: '#FFFFFF',
  screen: '#F7F8F7',
  softBackground: '#F3F5F4',
  border: '#E5E9E6',
  divider: '#ECEEED',
  error: '#E1483F',
  errorBackground: '#FDECEC',
  // 관리자 웹 상태 표시용(앱에는 같은 이름이 없음). 중복 확인 판정·경고·출처 태그 구분에 씁니다.
  warning: '#D9822B',
  warningBackground: '#FFF4E5',
  info: '#4B68CE', // 앱 CALENDAR_SATURDAY_COLOR 와 같은 파랑
  infoBackground: '#EEF2FC',
} as const;

/** 앱 카드·바텀시트와 같은 결의 부드러운 그림자 */
export const SOFT_SHADOW = '0 8px 24px rgba(16, 39, 30, 0.06)';
