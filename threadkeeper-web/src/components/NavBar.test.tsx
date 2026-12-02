import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

const pathname = { current: '/' };
vi.mock('next/router', () => ({ useRouter: () => ({ pathname: pathname.current }) }));

vi.mock('@/api/client', async () => {
  const actual = await vi.importActual<typeof import('@/api/client')>('@/api/client');
  return { ...actual, threadKeeperClient: { shutdown: vi.fn() } };
});

import NavBar from '@/components/NavBar';
import { threadKeeperClient } from '@/api/client';

const shutdown = threadKeeperClient.shutdown as unknown as ReturnType<typeof vi.fn>;

beforeEach(() => {
  vi.restoreAllMocks();
  shutdown.mockReset();
});

describe('nav bar', () => {
  it('reaches every screen, so no page is a dead end', () => {
    pathname.current = '/settings/providers';
    render(<NavBar />);

    const nav = screen.getByRole('navigation', { name: '주 메뉴' });
    for (const [label, href] of [
      ['스레드', '/'],
      ['오늘', '/today'],
      ['새 스레드', '/threads/new'],
      ['알림', '/settings/notifications'],
      ['AI 도구 연동', '/settings/providers'],
    ]) {
      expect(screen.getByRole('link', { name: label })).toHaveAttribute('href', href);
    }
    expect(nav).toBeInTheDocument();
  });

  it('marks the current page for assistive tech', () => {
    pathname.current = '/today';
    render(<NavBar />);

    expect(screen.getByRole('link', { name: '오늘' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: '스레드' })).not.toHaveAttribute('aria-current');
  });

  it('does not mark the home link on every page just because its href is /', () => {
    pathname.current = '/settings/notifications';
    render(<NavBar />);

    expect(screen.getByRole('link', { name: '스레드' })).not.toHaveAttribute('aria-current');
    expect(screen.getByRole('link', { name: '알림' })).toHaveAttribute(
      'aria-current',
      'page',
    );
  });

  it('turns everything off once confirmed, and says how it comes back', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    shutdown.mockResolvedValue(undefined);
    render(<NavBar />);

    await userEvent.click(screen.getByRole('button', { name: '끄기' }));

    await waitFor(() => expect(shutdown).toHaveBeenCalledTimes(1));
    expect(await screen.findByRole('status')).toHaveTextContent('다음 로그인 때 다시 켜져요');
    expect(screen.queryByRole('button', { name: '끄기' })).not.toBeInTheDocument();
  });

  it('asks first, and does nothing when declined', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    render(<NavBar />);

    await userEvent.click(screen.getByRole('button', { name: '끄기' }));

    expect(confirm).toHaveBeenCalledTimes(1);
    expect(shutdown).not.toHaveBeenCalled();
  });

  it('keeps the button and shows why when the API refuses', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    shutdown.mockRejectedValue(new Error('Network Error'));
    render(<NavBar />);

    await userEvent.click(screen.getByRole('button', { name: '끄기' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Network Error');
    expect(screen.getByRole('button', { name: '끄기' })).toBeEnabled();
  });
});
