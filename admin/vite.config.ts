import { fileURLToPath, URL } from 'node:url';

import react from '@vitejs/plugin-react';
import { loadEnv, type Connect, type Plugin } from 'vite';
import { defineConfig } from 'vitest/config';

/**
 * /admin(끝 슬래시 없음)으로 들어오면 /admin/ 으로 넘깁니다. 라우터가 홈 주소를 /admin 으로 만들기 때문에,
 * 이 주소에서 새로고침·뒤로가기를 하면 Vite 가 화면 대신 "base URL" 안내를 띄우던 문제를 막습니다.
 * 운영은 nginx 에서 같은 처리를 합니다(README 배포 절).
 */
function adminTrailingSlashRedirect(): Plugin {
  const redirect: Connect.NextHandleFunction = (req, res, next) => {
    const [pathname, query] = (req.url ?? '').split('?');
    if (pathname !== '/admin') return next();
    res.statusCode = 301;
    res.setHeader('Location', query ? `/admin/?${query}` : '/admin/');
    res.end();
  };

  return {
    name: 'admin-trailing-slash-redirect',
    configureServer: (server) => {
      server.middlewares.use(redirect);
    },
    configurePreviewServer: (server) => {
      server.middlewares.use(redirect);
    },
  };
}

/**
 * 관리자 웹은 운영에서 ssabangpalbang.kr/admin/ 아래에 올라갑니다(API 와 같은 주소 → 쿠키 세션 단순화).
 * 개발 서버는 /api 요청을 VITE_DEV_API_TARGET(기본 로컬 백엔드)로 넘깁니다.
 */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'VITE_');

  return {
    base: '/admin/',
    plugins: [react(), adminTrailingSlashRedirect()],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    server: {
      port: 5174,
      proxy: {
        '/api': {
          target: env.VITE_DEV_API_TARGET || 'http://localhost:8080',
          changeOrigin: true,
        },
      },
    },
    test: {
      environment: 'node',
      include: ['src/**/*.test.ts'],
    },
  };
});
