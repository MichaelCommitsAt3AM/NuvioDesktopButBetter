import { afterEach, beforeEach, expect, it, vi } from 'vitest';

const call = vi.hoisted(() => vi.fn());
vi.mock('../../bridge', () => ({ call: (...args: unknown[]) => call(...args) }));

import { requestWatchedArtwork } from './watchedArtwork';

beforeEach(() => { vi.useFakeTimers(); call.mockReset().mockResolvedValue({}); });
afterEach(() => { vi.useRealTimers(); });

it('sends the cards that came into view together as one request, once each', () => {
  requestWatchedArtwork({ type: 'movie', id: 'tt1' });
  requestWatchedArtwork({ type: 'series', id: 'tt2' });
  requestWatchedArtwork({ type: 'movie', id: 'tt1' });
  expect(call).not.toHaveBeenCalled();
  vi.advanceTimersByTime(200);
  expect(call).toHaveBeenCalledTimes(1);
  expect(call).toHaveBeenCalledWith('watched.artwork', { items: [{ type: 'movie', id: 'tt1' }, { type: 'series', id: 'tt2' }] });
});

it('starts a new request for cards seen later', () => {
  requestWatchedArtwork({ type: 'movie', id: 'tt1' });
  vi.advanceTimersByTime(200);
  requestWatchedArtwork({ type: 'movie', id: 'tt3' });
  vi.advanceTimersByTime(200);
  expect(call).toHaveBeenCalledTimes(2);
  expect(call).toHaveBeenLastCalledWith('watched.artwork', { items: [{ type: 'movie', id: 'tt3' }] });
});
