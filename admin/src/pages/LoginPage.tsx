import { LockOutlined, UserOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Flex, Form, Input, Typography } from 'antd';
import { useState } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';

import { isMockAuth, type LoginRequest } from '@/api/auth';
import { ApiError } from '@/api/client';
import { useAuth } from '@/auth/context';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { BrandMark } from '@/components/BrandMark';
import { FullPageSpinner } from '@/components/FullPageSpinner';

/** 앱 로그인 화면과 같은 배경: 위쪽만 연한 그린, 아래로 갈수록 흰색 */
const LOGIN_BACKGROUND = `linear-gradient(180deg, ${BRAND.loginGradientTop} 0%, #FFFFFF 70%)`;

/** 관리자 전용 로그인. 앱 계정 로그인과 분리된 관리자 세션을 씁니다(BE-071). */
export function LoginPage() {
  const { session, booting, login } = useAuth();
  const navigate = useNavigate();
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (booting) return <FullPageSpinner />;
  if (session) return <Navigate to="/" replace />;

  const onFinish = async (values: LoginRequest) => {
    setSubmitting(true);
    setError(null);
    try {
      await login(values);
      // 막혔던 주소로 돌아가지 않고 항상 홈에서 시작합니다(이전 관리자의 맥락이 남지 않게).
      navigate('/', { replace: true });
    } catch (caught) {
      setError(
        caught instanceof ApiError
          ? caught.message
          : '로그인하지 못했어요. 잠시 후 다시 시도해 주세요.',
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Flex
      vertical
      align="center"
      justify="center"
      gap={28}
      style={{ minHeight: '100vh', padding: 24, background: LOGIN_BACKGROUND }}
    >
      <BrandMark height={44} center />
      <Card
        variant="borderless"
        style={{ width: '100%', maxWidth: 400, borderRadius: 24, boxShadow: SOFT_SHADOW }}
        styles={{ body: { padding: 32 } }}
      >
        <h1 className="display-title" style={{ margin: 0, fontSize: 26, lineHeight: '34px' }}>
          로그인
        </h1>
        <Typography.Paragraph type="secondary" style={{ marginTop: 8, marginBottom: 24 }}>
          운영 담당자만 로그인할 수 있어요.
        </Typography.Paragraph>

        {isMockAuth && (
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 16 }}
            title="개발용 가짜 로그인"
            description="아이디 admin(전체 권한) 또는 viewer(커뮤니티만), 비밀번호는 아무 값이나 입력하세요."
          />
        )}
        {error && <Alert type="error" showIcon style={{ marginBottom: 16 }} title={error} />}

        <Form<LoginRequest> layout="vertical" onFinish={onFinish} requiredMark={false} size="large">
          <Form.Item
            label="아이디"
            name="loginId"
            rules={[{ required: true, message: '아이디를 입력해 주세요.' }]}
          >
            <Input
              prefix={<UserOutlined style={{ color: BRAND.placeholder }} />}
              autoComplete="username"
              autoFocus
            />
          </Form.Item>
          <Form.Item
            label="비밀번호"
            name="password"
            rules={[{ required: true, message: '비밀번호를 입력해 주세요.' }]}
          >
            <Input.Password
              prefix={<LockOutlined style={{ color: BRAND.placeholder }} />}
              autoComplete="current-password"
            />
          </Form.Item>
          {/* 앱 로그인 버튼과 같은 모양: 연한 민트 배경 + 그린 글자 */}
          <Button
            htmlType="submit"
            block
            loading={submitting}
            style={{
              marginTop: 8,
              height: 52,
              borderRadius: 16,
              border: 'none',
              background: BRAND.mint,
              color: BRAND.primary,
              fontSize: 16,
              fontWeight: 700,
            }}
          >
            로그인
          </Button>
        </Form>
      </Card>
      <Typography.Text style={{ color: BRAND.placeholder, fontSize: 12 }}>
        © 싸방팔방 · 운영자 전용 페이지
      </Typography.Text>
    </Flex>
  );
}
