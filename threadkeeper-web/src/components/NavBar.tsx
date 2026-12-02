import { useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/router';
import { describeApiError, threadKeeperClient } from '@/api/client';

const LINKS = [
  { href: '/', label: '스레드' },
  { href: '/today', label: '오늘' },
  { href: '/threads/new', label: '새 스레드' },
  { href: '/settings/notifications', label: '알림' },
  { href: '/settings/providers', label: 'AI 도구 연동' },
];

/**
 * The one navigation for every page, rendered from _app so no page has to
 * remember it. It replaces the "← Back" link each page used to carry: going
 * home was the only way out of a settings screen, so every destination now
 * sits one click away instead.
 */
export default function NavBar() {
  const router = useRouter();

  return (
    <nav
      aria-label="주 메뉴"
      style={{
        display: 'flex',
        gap: '14px',
        padding: '12px 20px',
        borderBottom: '1px solid #ddd',
        marginBottom: '4px',
      }}
    >
      {LINKS.map((link) => {
        const current = router.pathname === link.href;
        return (
          <Link
            key={link.href}
            href={link.href}
            aria-current={current ? 'page' : undefined}
            style={{ fontWeight: current ? 600 : 400 }}
          >
            {link.label}
          </Link>
        );
      })}
      <ShutdownButton />
    </nav>
  );
}

/**
 * Turns the whole local stack off. There is no matching "on": once it works,
 * this page is gone too, so the message says how it comes back.
 */
function ShutdownButton() {
  const [state, setState] = useState<'idle' | 'stopping' | 'stopped'>('idle');
  const [error, setError] = useState<string | null>(null);

  async function shutdown() {
    const confirmed = window.confirm(
      'ThreadKeeper를 꺼요. 웹·API·DB가 모두 종료되고 다음 로그인 때 다시 켜져요. 계속할까요?',
    );
    if (!confirmed) return;
    setState('stopping');
    setError(null);
    try {
      await threadKeeperClient.shutdown();
      setState('stopped');
    } catch (err) {
      setError(describeApiError(err, '끄지 못했어요.'));
      setState('idle');
    }
  }

  return (
    <span style={{ marginLeft: 'auto', display: 'flex', gap: '8px', alignItems: 'center' }}>
      {error && <span role="alert">오류: {error}</span>}
      {state === 'stopped' ? (
        <span role="status">종료했어요. 이 탭은 닫아도 되고, 다음 로그인 때 다시 켜져요.</span>
      ) : (
        <button onClick={shutdown} disabled={state === 'stopping'}>
          {state === 'stopping' ? '끄는 중...' : '끄기'}
        </button>
      )}
    </span>
  );
}
