import { call } from '../../bridge';

/**
 * Library > Watched: some watch-history titles arrive without a poster. Their
 * cards report themselves here when they scroll into view, and the titles seen in
 * the same moment go to the bridge as one `watched.artwork` request. The bridge
 * looks up only those (skipping ones already saved, in flight or recently failed)
 * and re-emits the watched/catalog snapshots as artwork arrives.
 */
const BATCH_DELAY_MS = 120;
const pending = new Map<string, { type: string; id: string }>();
let timer: ReturnType<typeof setTimeout> | undefined;

export function requestWatchedArtwork(item: { type: string; id: string }): void {
  pending.set(`${item.type}:${item.id}`, { type: item.type, id: item.id });
  if (timer !== undefined) return;
  timer = setTimeout(flushWatchedArtwork, BATCH_DELAY_MS);
}

export function flushWatchedArtwork(): void {
  if (timer !== undefined) clearTimeout(timer);
  timer = undefined;
  if (!pending.size) return;
  const items = [...pending.values()];
  pending.clear();
  void call('watched.artwork', { items }).catch(() => {});
}
