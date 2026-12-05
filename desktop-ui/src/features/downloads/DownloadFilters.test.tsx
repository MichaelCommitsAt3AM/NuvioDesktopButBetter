import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { DownloadFiltersPage } from './DownloadFilters';

const bridge = vi.hoisted(() => ({ snapshot: undefined as unknown, call: vi.fn(async () => ({})) }));
vi.mock('../../bridge', () => ({
  useFeatureSnapshot: () => bridge.snapshot,
  call: (...args: unknown[]) => (bridge.call as (...a: unknown[]) => Promise<unknown>)(...args),
  refreshFeature: vi.fn(async () => ({})),
}));
const GB = 1024 ** 3;
const filter = (overrides = {}) => ({ filter: {
  maxResolution: 'fhd_1080', maxSizeBytes: 15 * GB, showUnknownSizeStreams: false, allowedSources: ['webdl', 'webrip'], minMaxSizeBytes: 3 * GB, maxMaxSizeBytes: 20 * GB,
  bitrateLimitEnabled: true, maxBitrateKbps: 6000, scaleBitrateByCodec: true, minMaxBitrateKbps: 1000, maxMaxBitrateKbps: 40000,
  dataUse: 'balanced', resolutions: ['uhd_4k', 'fhd_1080', 'hd_720'], tierLimitsKbps: { uhd_4k: 27000, fhd_1080: 6000, hd_720: 2400 },
  levelKbps: { low: 4000, balanced: 6000, high: 12000 }, choicesKbps: { uhd_4k: [20000, 27000], fhd_1080: [4000, 6000], hd_720: [2000, 2400] }, ...overrides,
} });
beforeEach(() => { bridge.snapshot = undefined; bridge.call.mockClear(); });
afterEach(cleanup);
const page = (entry: Parameters<typeof MemoryRouter>[0]['initialEntries'] = ['/settings/downloads']) => render(<MemoryRouter initialEntries={entry}><DownloadFiltersPage /></MemoryRouter>);

it('goes back to Settings by default', () => {
  page();
  expect(screen.getByRole('link', { name: 'Back to Settings' })).toHaveAttribute('href', '/settings');
});

it('goes back to the page that opened it', () => {
  page([{ pathname: '/settings/downloads', state: { returnTo: '/library/downloads' } }]);
  expect(screen.getByRole('link', { name: 'Back' })).toHaveAttribute('href', '/library/downloads');
});

it('offers data use levels with their data per hour and saves the chosen level', () => {
  bridge.snapshot = filter();
  page();
  const levels = screen.getByRole('radiogroup', { name: 'Data use' });
  expect(within(levels).getByRole('radio', { name: /Balanced.*~2\.7 GB\/h/ })).toHaveAttribute('aria-checked', 'true');
  fireEvent.click(within(levels).getByRole('radio', { name: /Data Saver/ }));
  expect(bridge.call).toHaveBeenCalledWith('downloads.filter.setDataUse', { preset: 'LOW' });
  expect(screen.queryByRole('button', { name: /^4K:/ })).toBeNull();
});

it('shows per-resolution limits under Custom and picks one from the options sheet', () => {
  bridge.snapshot = filter({ dataUse: 'custom' });
  page();
  fireEvent.click(screen.getByRole('button', { name: '4K: 27 Mbps' }));
  const sheet = screen.getByRole('listbox', { name: '4K' });
  expect(within(sheet).getByRole('option', { name: /27 Mbps/ })).toHaveAttribute('aria-selected', 'true');
  fireEvent.click(within(sheet).getByRole('option', { name: /20 Mbps · 9\.0 GB\/h/ }));
  expect(bridge.call).toHaveBeenCalledWith('downloads.filter.setTierBitrateKbps', { tier: 'UHD_4K', kbps: 20000 });
});

it('offers sizes from the minimum in a sheet', () => {
  bridge.snapshot = filter();
  page();
  fireEvent.click(screen.getByRole('button', { name: 'Maximum file size: 15 GB' }));
  const sizes = within(screen.getByRole('listbox', { name: 'Maximum file size' })).getAllByRole('option');
  expect(sizes[0]).toHaveTextContent('3 GB');
  fireEvent.click(sizes[1]);
  expect(bridge.call).toHaveBeenCalledWith('downloads.filter.setMaxSizeBytes', { bytes: 4 * GB });
});

it('asks in a sheet before resetting', async () => {
  bridge.snapshot = filter();
  page();
  fireEvent.click(screen.getByRole('button', { name: /Reset to defaults/ }));
  expect(bridge.call).not.toHaveBeenCalledWith('downloads.filter.reset', {});
  fireEvent.click(within(await screen.findByRole('dialog', { name: 'Reset download filter?' })).getByRole('button', { name: 'Reset to defaults' }));
  expect(bridge.call).toHaveBeenCalledWith('downloads.filter.reset', {});
});

it('turns the bitrate limit off with its switch', () => {
  bridge.snapshot = filter();
  page();
  fireEvent.click(screen.getByRole('checkbox', { name: 'Limit by bitrate' }));
  expect(bridge.call).toHaveBeenCalledWith('downloads.filter.setBitrateLimitEnabled', { enabled: false });
});

const withPreview = (overrides = {}) => filter({
  previewLevelKbps: { fhd_1080: { low: 4000, balanced: 6000, high: 12000 }, uhd_4k: { low: 18100, balanced: 27000, high: 54000 } },
  releaseBandsKbps: { fhd_1080: [4000, 10000, 20000, 40000], uhd_4k: [10000, 30000, 50000, 90000] }, hevcBitrateFactor: 0.6, ...overrides,
});

it('names the levels with their taglines and says which release types the limit keeps', () => {
  bridge.snapshot = withPreview();
  page();
  const levels = screen.getByRole('radiogroup', { name: 'Data use' });
  expect(within(levels).getByRole('radio', { name: /High Quality.*Near disc quality.*~5\.4 GB\/h/ })).toBeInTheDocument();
  expect(screen.getByText('Keeps compact files and lighter streaming files · skips larger streaming files, Blu-ray encodes and remuxes.')).toBeInTheDocument();
});

it('previews 4K without saving anything, describing the HEVC limit', () => {
  bridge.snapshot = withPreview();
  page();
  fireEvent.click(within(screen.getByRole('radiogroup', { name: 'Preview resolution' })).getByRole('radio', { name: '4K' }));
  // 27 Mbps at 4K, held to 16.2 Mbps for HEVC: about 7.3 GB an hour.
  expect(within(screen.getByRole('radiogroup', { name: 'Data use' })).getByRole('radio', { name: /Balanced.*~7\.3 GB\/h/ })).toBeInTheDocument();
  expect(screen.getByText(/^For HEVC files: Keeps compact files and lighter streaming files/)).toBeInTheDocument();
  expect(bridge.call).not.toHaveBeenCalled();
});

it('describes the H.264 limit at 4K when the HEVC allowance is off', () => {
  bridge.snapshot = withPreview({ scaleBitrateByCodec: false });
  page();
  fireEvent.click(within(screen.getByRole('radiogroup', { name: 'Preview resolution' })).getByRole('radio', { name: '4K' }));
  expect(screen.getByText(/^Keeps compact files and lighter streaming files/)).toBeInTheDocument();
});
