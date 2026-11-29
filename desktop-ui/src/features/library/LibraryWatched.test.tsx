import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { LibraryPage } from './LibraryPage';

const bridge = vi.hoisted(() => ({
  watched: undefined as Record<string, unknown> | undefined,
  call: vi.fn(),
  refresh: vi.fn(),
}));

vi.mock('../../bridge', () => ({
  useSelector: (select: (state: unknown) => unknown) => select({ library: { items: [], loading: false, error: null }, session: { activeProfile: 7 } }),
  useFeatureSnapshot: (topic: string) => topic === 'watched' ? bridge.watched
    : topic === 'libraryExtras' ? { layout: 'horizontal', sort: 'added_desc', source: 'local', sortOptions: [], orderedKeys: [], items: [], sections: [] }
    : undefined,
  call: (...args: unknown[]) => bridge.call(...args),
  refreshFeature: (...args: unknown[]) => bridge.refresh(...args),
  actions: { addToLibrary: vi.fn(), removeFromLibrary: vi.fn() },
}));
vi.mock('../../components/ProgressiveMount', () => ({ useProgressiveCount: (count: number) => count }));

const media = (id: string, type: string, name: string) => ({ id, type, name, poster: null, background: null, logo: null, description: '', releaseInfo: '2026', rating: null, genres: [] });
const watched = (overrides: Record<string, unknown> = {}) => ({
  loading: false,
  sort: 'recently_watched',
  sortOptions: ['recently_watched', 'oldest_watched', 'title_asc'],
  movies: { key: 'watched:movie', total: 1, items: [media('tt1', 'movie', 'Spider-Man')] },
  series: { key: 'watched:series', total: 1, items: [media('tt9', 'series', 'Henry Danger')] },
  ...overrides,
});
const openWatchedTab = () => {
  render(<MemoryRouter initialEntries={['/library']}><LibraryPage /></MemoryRouter>);
  fireEvent.click(screen.getByRole('tab', { name: 'Watched' }));
};

beforeEach(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} });
  vi.stubGlobal('matchMedia', () => ({ matches: false }));
  bridge.call.mockReset().mockResolvedValue({});
  bridge.refresh.mockReset().mockResolvedValue({});
  bridge.watched = watched();
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

it('puts the Watched tab between Saved and Cloud', () => {
  render(<MemoryRouter initialEntries={['/library']}><LibraryPage /></MemoryRouter>);
  expect(screen.getAllByRole('tab').map(tab => tab.textContent)).toEqual(['Saved', 'Watched', 'Cloud']);
});

it('shows a Movies row and a Series row of watched posters, each ticked', async () => {
  openWatchedTab();
  await waitFor(() => expect(bridge.refresh).toHaveBeenCalledWith('watched'));
  expect(screen.getByRole('heading', { name: 'Movies' })).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'Series' })).toBeInTheDocument();
  for (const name of ['Open Spider-Man', 'Open Henry Danger']) {
    expect(within(screen.getByRole('button', { name })).getByLabelText('Watched')).toBeInTheDocument();
  }
  // The Saved tab's layout toggle belongs to Saved only.
  expect(screen.queryByRole('button', { name: 'Show vertical grid' })).toBeNull();
});

it('sorts through the Kotlin watched sort chip', async () => {
  openWatchedTab();
  const chip = screen.getByRole('button', { name: 'Sort Library' });
  expect(chip).toHaveTextContent('Recently Watched');
  fireEvent.click(chip);
  expect(screen.getByRole('option', { name: 'Oldest Watched' })).toBeInTheDocument();
  fireEvent.click(screen.getByRole('option', { name: 'Title A–Z' }));
  await waitFor(() => expect(bridge.call).toHaveBeenCalledWith('watched.setSort', { sort: 'title_asc' }));
});

it('opens a row in full screen with its localized title', async () => {
  openWatchedTab();
  fireEvent.click(screen.getByRole('button', { name: 'View all Series' }));
  await waitFor(() => expect(bridge.call).toHaveBeenCalledWith('catalog.open', { key: 'watched:series', source: 'watched', title: 'Series', subtitle: 'Watched' }));
});

it('asks for artwork only for poster-less cards that come into view', async () => {
  const observed: Element[] = [];
  let notify: ((entries: { isIntersecting: boolean; target: Element }[]) => void) | undefined;
  vi.stubGlobal('IntersectionObserver', class {
    constructor(callback: (entries: { isIntersecting: boolean; target: Element }[]) => void) { notify = callback; }
    observe(node: Element) { observed.push(node); }
    disconnect() {}
  });
  bridge.watched = watched({
    movies: { key: 'watched:movie', total: 2, items: [media('tt1', 'movie', 'No Poster'), { ...media('tt2', 'movie', 'Has Poster'), poster: 'https://img/p.jpg' }] },
    series: { key: 'watched:series', total: 0, items: [] },
  });
  openWatchedTab();
  // Only the poster-less card is watched for visibility.
  expect(observed).toHaveLength(1);
  expect(observed[0]).toHaveAccessibleName('Open No Poster');
  notify?.([{ isIntersecting: true, target: observed[0] }]);
  await waitFor(() => expect(bridge.call).toHaveBeenCalledWith('watched.artwork', { items: [{ type: 'movie', id: 'tt1' }] }));
});

it('loads the next titles of a row as it nears its end, once per batch', async () => {
  bridge.watched = watched({
    movies: { key: 'watched:movie', total: 40, hasMore: true, items: Array.from({ length: 18 }, (_, index) => media(`tt${index}`, 'movie', `Movie ${index}`)) },
  });
  openWatchedTab();
  // jsdom has no layout, so the rail always reads as "near the end".
  await waitFor(() => expect(bridge.call).toHaveBeenCalledWith('watched.loadMore', { row: 'movie' }));
  expect(bridge.call.mock.calls.filter(([method]) => method === 'watched.loadMore')).toHaveLength(1);
});

it('stops loading once a row shows every title', () => {
  bridge.watched = watched({
    movies: { key: 'watched:movie', total: 2, hasMore: false, items: [media('tt1', 'movie', 'One'), media('tt2', 'movie', 'Two')] },
  });
  openWatchedTab();
  expect(bridge.call.mock.calls.some(([method]) => method === 'watched.loadMore')).toBe(false);
});

it('shows the empty state when nothing has been watched', () => {
  bridge.watched = watched({ movies: { key: 'watched:movie', total: 0, items: [] }, series: { key: 'watched:series', total: 0, items: [] } });
  openWatchedTab();
  expect(screen.getByText('Nothing watched yet')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Sort Library' })).toBeNull();
});
