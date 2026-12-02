import { useEffect } from 'react';
import Link from 'next/link';
import { threadKeeperClient } from '@/api/client';
import { useAsyncResource } from '@/lib/useAsyncResource';
import { formatTimestamp } from '@/lib/format';
import { PROVIDER_LABEL, label } from '@/lib/labels';

export default function ImportStatus() {
  const resource = useAsyncResource(async () => ({
    ...await threadKeeperClient.getImportStatus(),
    checkedAt: Date.now(),
  }));
  const reload = resource.reload;

  useEffect(() => {
    const timer = setInterval(reload, 60_000);
    window.addEventListener('focus', reload);
    return () => {
      clearInterval(timer);
      window.removeEventListener('focus', reload);
    };
  }, [reload]);

  const status = resource.data;
  return (
    <aside aria-label="수집 상태" style={{ padding: '10px 20px', background: '#f5f5f5', fontSize: '14px' }}>
      {resource.error ? (
        <span role="alert">수집 상태를 확인하지 못했어요. API 연결을 확인해 주세요. </span>
      ) : !status ? (
        <span>수집 상태 확인 중… </span>
      ) : (
        <>
          <strong>
            {status.enabled ? `자동 수집 켜짐 · ${Math.round(status.checkDelayMs / 60_000)}분 간격` : '자동 수집 꺼짐'}
          </strong>
          {status.connections.length === 0 && <span> · 수집할 연결이 없어요.</span>}
          {status.connections.map((connection) => {
            const delayed = status.enabled && connection.lastImportAt !== null &&
              status.checkedAt - new Date(connection.lastImportAt).getTime() > status.checkDelayMs * 2;
            return (
              <span key={connection.id} style={{ marginLeft: '12px' }}>
                {label(PROVIDER_LABEL, connection.provider)} · 마지막 수집 {formatTimestamp(connection.lastImportAt)}
                {delayed && ' · 갱신 지연'}
                {connection.lastErrorMessage && <span role="alert"> · {connection.lastErrorMessage}</span>}
              </span>
            );
          })}
        </>
      )}{' '}
      <Link href="/settings/providers">수집 설정</Link>
    </aside>
  );
}
