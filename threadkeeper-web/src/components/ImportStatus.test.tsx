import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import ImportStatus from '@/components/ImportStatus';
import { threadKeeperClient } from '@/api/client';
import { providerConnection } from '@/test/fixtures';

vi.mock('@/api/client', () => ({ threadKeeperClient: { getImportStatus: vi.fn() } }));
const getStatus = vi.mocked(threadKeeperClient.getImportStatus);

beforeEach(() => vi.clearAllMocks());

describe('import status', () => {
  it('warns when automatic imports are disabled and shows last successful imports', async () => {
    getStatus.mockResolvedValue({ enabled: false, checkDelayMs: 3600000, connections: [providerConnection] });
    render(<ImportStatus />);
    expect(await screen.findByText('자동 수집 꺼짐')).toBeInTheDocument();
    expect(screen.getByText(/Codex.*마지막 수집/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '수집 설정' })).toHaveAttribute('href', '/settings/providers');
  });

  it('shows a failed provider alongside the active schedule', async () => {
    getStatus.mockResolvedValue({ enabled: true, checkDelayMs: 3600000,
      connections: [{ ...providerConnection, status: 'ERROR', lastErrorMessage: '브리지 실행 실패' }] });
    render(<ImportStatus />);
    expect(await screen.findByText('자동 수집 켜짐 · 60분 간격')).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('브리지 실행 실패');
  });

  it('does not claim imports are disabled when the status API fails', async () => {
    getStatus.mockRejectedValue(new Error('offline'));
    render(<ImportStatus />);
    expect(await screen.findByText(/수집 상태를 확인하지 못했어요/)).toBeInTheDocument();
    expect(screen.queryByText('자동 수집 꺼짐')).not.toBeInTheDocument();
  });

  it('warns when successful imports are older than two intervals', async () => {
    getStatus.mockResolvedValue({ enabled: true, checkDelayMs: 3600000,
      connections: [{ ...providerConnection, lastImportAt: '2026-10-04T00:00:00Z' }] });
    render(<ImportStatus />);
    expect(await screen.findByText(/갱신 지연/)).toBeInTheDocument();
  });
});
