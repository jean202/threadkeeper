import { useState } from 'react';
import Link from 'next/link';
import { threadKeeperClient } from '@/api/client';
import { ThreadResponse, ThreadSearchParams } from '@/types/thread';
import { PortfolioReadiness } from '@/types/portfolio';
import PortfolioReadinessBadge from '@/components/PortfolioReadinessBadge';
import ThreadSearchForm from '@/components/ThreadSearchForm';
import LoadError from '@/components/LoadError';
import { useAsyncResource } from '@/lib/useAsyncResource';
import { STATUS_LABEL, label } from '@/lib/labels';

interface HomeData {
  threads: ThreadResponse[];
  readiness: Map<string, PortfolioReadiness>;
  /** Which filters produced this list, so a stale result is recognisable. */
  params: ThreadSearchParams;
}

const NO_FILTERS: ThreadSearchParams = {};
const PAGE_SIZE = 20;

export default function Home() {
  // Held as one object so the identity only changes when a search is submitted;
  // the hook restarts its request on exactly that change.
  const [search, setSearch] = useState<ThreadSearchParams>(NO_FILTERS);
  // Which filters the current error belongs to. The hook keeps an error on
  // screen until the next attempt settles, so without this a fresh search would
  // briefly inherit the failure of the one before it.
  const [failedSearch, setFailedSearch] = useState<ThreadSearchParams | null>(null);
  // The page belongs to the search it was chosen on; a new search starts at page 1.
  const [paging, setPaging] = useState<{ search: ThreadSearchParams | null; page: number }>({ search: null, page: 1 });

  const resource = useAsyncResource<HomeData>(async () => {
    try {
      const [threads, readiness] = await Promise.all([
        threadKeeperClient.listThreads(search),
        threadKeeperClient.getPortfolioReadiness(),
      ]);
      return { threads, readiness, params: search };
    } catch (err) {
      setFailedSearch(search);
      throw err;
    }
  }, [search]);

  // The list on screen still belongs to the previous filters until the new
  // request settles. Showing it beats flashing an empty page -- but once that
  // request has failed, the failure has to be shown too, or the button sits on
  // "Searching..." forever while the retries (or a final 4xx) go unseen.
  const stale = resource.data !== null && resource.data.params !== search;
  const searchFailed = stale && resource.error !== null && failedSearch === search;
  const searching = stale && !searchFailed;
  const filtered = Object.values(search).some((value) => value !== undefined);

  const loaded = resource.data;
  const totalPages = loaded ? Math.max(1, Math.ceil(loaded.threads.length / PAGE_SIZE)) : 1;
  const page = loaded && paging.search === loaded.params ? Math.min(paging.page, totalPages) : 1;
  const goTo = (next: number) => {
    if (!loaded) return;
    setPaging({ search: loaded.params, page: next });
    window.scrollTo?.({ top: 0 });
  };

  const results = !loaded ? null : loaded.threads.length === 0 ? (
    <p>{filtered ? '조건에 맞는 스레드가 없어요.' : '아직 스레드가 없어요.'}</p>
  ) : (
    <>
      <p>총 {loaded.threads.length}개</p>
      <ul>
        {loaded.threads.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE).map((thread) => (
          <li key={thread.id}>
            <Link href={`/threads/${thread.id}`}>{thread.title}</Link> - {label(STATUS_LABEL, thread.status)}
            <PortfolioReadinessBadge readiness={loaded.readiness.get(thread.projectKey)} />
          </li>
        ))}
      </ul>
      {totalPages > 1 && (
        <nav aria-label="페이지" style={{ display: 'flex', gap: '8px', alignItems: 'center' }}>
          <button type="button" onClick={() => goTo(page - 1)} disabled={page <= 1}>
            이전
          </button>
          <span>
            {page} / {totalPages}
          </span>
          <button type="button" onClick={() => goTo(page + 1)} disabled={page >= totalPages}>
            다음
          </button>
        </nav>
      )}
    </>
  );

  return (
    <div style={{ padding: '20px' }}>
      <h1>ThreadKeeper</h1>
      <h2>스레드</h2>
      <ThreadSearchForm onSearch={setSearch} busy={searching} />

      {resource.loading && <div>불러오는 중...</div>}
      {!resource.loading && (!resource.data || searchFailed) && (
        <LoadError
          error={resource.error ?? '스레드 목록을 불러오지 못했어요'}
          code={resource.errorCode}
          failures={resource.failures}
          retrying={resource.retrying}
          onRetry={resource.reload}
        />
      )}
      {results}
    </div>
  );
}
