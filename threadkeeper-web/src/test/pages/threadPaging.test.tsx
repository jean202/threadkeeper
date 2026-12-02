import { describe, expect, it, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

vi.mock('@/api/client', async () => {
  const actual = await vi.importActual<typeof import('@/api/client')>('@/api/client');
  return {
    ...actual,
    threadKeeperClient: { listThreads: vi.fn(), getPortfolioReadiness: vi.fn() },
  };
});

import Home from '@/pages/index';
import { threadKeeperClient } from '@/api/client';
import { threadListItem } from '@/test/fixtures';

const client = threadKeeperClient as unknown as Record<string, ReturnType<typeof vi.fn>>;

function threads(count: number) {
  return Array.from({ length: count }, (_, i) => ({ ...threadListItem, id: i + 1, title: `스레드 ${i + 1}` }));
}

beforeEach(() => {
  vi.clearAllMocks();
  client.getPortfolioReadiness.mockResolvedValue(new Map());
});

describe('thread list paging', () => {
  it('shows 20 threads per page and moves between pages', async () => {
    const user = userEvent.setup();
    client.listThreads.mockResolvedValue(threads(45));
    render(<Home />);

    expect(await screen.findByText('스레드 1')).toBeInTheDocument();
    expect(screen.getByText('스레드 20')).toBeInTheDocument();
    expect(screen.queryByText('스레드 21')).not.toBeInTheDocument();
    expect(screen.getByText('1 / 3')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '이전' })).toBeDisabled();

    await user.click(screen.getByRole('button', { name: '다음' }));
    expect(screen.getByText('스레드 21')).toBeInTheDocument();
    expect(screen.queryByText('스레드 1')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '다음' }));
    expect(screen.getByText('스레드 45')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '다음' })).toBeDisabled();
  });

  it('hides the pager when everything fits on one page', async () => {
    client.listThreads.mockResolvedValue(threads(20));
    render(<Home />);

    expect(await screen.findByText('스레드 20')).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: '페이지' })).not.toBeInTheDocument();
  });

  it('goes back to page 1 after a new search', async () => {
    const user = userEvent.setup();
    client.listThreads.mockResolvedValue(threads(45));
    render(<Home />);
    await screen.findByText('스레드 1');
    await user.click(screen.getByRole('button', { name: '다음' }));
    expect(screen.getByText('2 / 3')).toBeInTheDocument();

    await user.type(screen.getByLabelText('키워드'), 'x');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(screen.getByText('1 / 3')).toBeInTheDocument());
    expect(screen.getByText('스레드 1')).toBeInTheDocument();
  });
});
