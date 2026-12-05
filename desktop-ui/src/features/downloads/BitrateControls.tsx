import type { CSSProperties, ReactNode } from 'react';
import { DropdownRow } from './FilterSettingsShared';

/**
 * Bitrate controls shared by the Download filter and Data Saver pages, ported from
 * NuvioMobileButBetter's BitrateQualityCards.kt: the data use tiles, the per-resolution
 * dropdowns shown under Custom, and the scale that marks common streaming levels.
 */
export type DataUse = 'low' | 'balanced' | 'high' | 'custom';
export const DATA_USE_LEVELS: DataUse[] = ['low', 'balanced', 'high', 'custom'];
export const DATA_USE_TITLES: Record<DataUse, string> = { low: 'Data Saver', balanced: 'Balanced', high: 'High Quality', custom: 'Custom' };
/** What each level is for, shown under its title on the Download filter. */
const DATA_USE_TAGLINES: Record<DataUse, string> = { low: 'Smaller files', balanced: 'Streaming quality', high: 'Near disc quality', custom: 'Your own limits' };

/** Short resolution names, as on mobile. */
export const TIER_LABELS: Record<string, string> = { uhd_4k: '4K', fhd_1080: '1080p', hd_720: '720p', sd: '480p' };

/** Data used per hour at [kbps], in GB (decimal, as on mobile). */
export function gigabytesPerHour(kbps: number) { return kbps * 1_000 / 8 * 3_600 / 1_000_000_000; }

/** One decimal place: "2.7". */
export function oneDecimal(value: number) { return (Math.round(value * 10) / 10).toFixed(1); }

/** "6", "2.4", "0.5": Mbps with one decimal place only when needed. */
export function formatMbps(kbps: number) {
  const tenths = Math.floor((kbps + 50) / 100);
  return tenths % 10 === 0 ? `${tenths / 10}` : `${Math.floor(tenths / 10)}.${tenths % 10}`;
}

export function CardHeading({ children }: { children: ReactNode }) {
  return <h3 className="bitrate-card-heading">{children}</h3>;
}

/**
 * Data Saver / Balanced / High Quality / Custom in a two-by-two grid; the levels show their data per
 * hour. With `showTaglines` each tile also says what the level is for; `headerTrailing` sits at the
 * end of the heading row.
 */
export function DataUseGrid({ selected, levelKbps, disabled, onSelect, showTaglines, headerTrailing }: {
  selected: string; levelKbps: Record<string, number>; disabled?: boolean; onSelect: (level: DataUse) => void; showTaglines?: boolean; headerTrailing?: ReactNode;
}) {
  return <div className="bitrate-data-use">
    <div className="bitrate-data-use-header"><CardHeading>Data use</CardHeading>{headerTrailing}</div>
    <div className="bitrate-data-use-grid" role="radiogroup" aria-label="Data use">
      {DATA_USE_LEVELS.map(level => <button type="button" key={level} role="radio" aria-checked={selected === level}
        className={`bitrate-data-use-tile${selected === level ? ' selected' : ''}`} disabled={disabled} onClick={() => onSelect(level)}>
        <strong>{DATA_USE_TITLES[level]}</strong>
        {showTaglines && <span className="bitrate-data-use-tagline">{DATA_USE_TAGLINES[level]}</span>}
        <span>{level === 'custom' ? 'Set each bitrate' : `~${oneDecimal(gigabytesPerHour(levelKbps[level] ?? 0))} GB/h`}</span>
      </button>)}
    </div>
  </div>;
}

/** The per-resolution dropdowns under Custom, in their own inset panel (each opens an options sheet). */
export function BitrateCustomRows({ heading, tiers, values, choices, disabled, onChange }: {
  heading: string; tiers: string[]; values: Record<string, number>; choices: Record<string, number[]>; disabled?: boolean;
  onChange: (tier: string, kbps: number) => void;
}) {
  return <div className="bitrate-custom-rows">
    <p>{heading}</p>
    {tiers.map(tier => {
      const current = values[tier] ?? 0;
      const options = [...new Set([...(choices[tier] ?? []), current])].sort((a, b) => a - b)
        .map(kbps => ({ key: String(kbps), label: `${formatMbps(kbps)} Mbps · ${oneDecimal(gigabytesPerHour(kbps))} GB/h` }));
      return <DropdownRow key={tier} title={TIER_LABELS[tier] ?? tier} selectedLabel={`${formatMbps(current)} Mbps`} selectedKey={String(current)} options={options} disabled={disabled}
        onSelect={option => onChange(tier, Number(option.key))} />;
    })}
  </div>;
}

/** Common streaming levels marked on the scale, which is full at the 4K one. */
const USAGE_MARKS = [{ label: 'SD', kbps: 1_500 }, { label: 'HD', kbps: 6_000 }, { label: '4K', kbps: 16_000 }];
const SCALE_MAX_KBPS = 16_000;

/** The bar: filled to [kbps], with a tick and a label for each streaming level. */
export function BitrateScale({ kbps }: { kbps: number }) {
  const fill = Math.min(1, Math.max(0.02, kbps / SCALE_MAX_KBPS));
  return <div className="bitrate-scale" role="img" aria-label={`${formatMbps(kbps)} Mbps`}>
    <div className="bitrate-scale-labels">{USAGE_MARKS.map((mark, index) => <span key={mark.label} className={index === USAGE_MARKS.length - 1 ? 'end' : ''} style={{ left: `${mark.kbps / SCALE_MAX_KBPS * 100}%` }}>{mark.label}</span>)}</div>
    <div className="bitrate-scale-track">
      <div className="bitrate-scale-fill" style={{ width: `${fill * 100}%` }} />
      {USAGE_MARKS.map(mark => <i key={mark.label} style={{ left: `${mark.kbps / SCALE_MAX_KBPS * 100}%` }} />)}
    </div>
    <small>0</small>
  </div>;
}

/**
 * Lowest-first resolution choice (720p, 1080p, 4K); the fill behind the selected one slides between them.
 * `compact` makes smaller segments, for a control beside a heading.
 */
export function ResolutionSegments({ options, selected, disabled, onSelect, compact, label = 'Max resolution' }: {
  options: string[]; selected: string; disabled?: boolean; onSelect: (tier: string) => void; compact?: boolean; label?: string;
}) {
  const index = options.indexOf(selected);
  const style = { '--segment-count': options.length, '--segment-index': Math.max(0, index) } as CSSProperties;
  return <div className={`bitrate-resolution-segments${compact ? ' compact' : ''}`} role="radiogroup" aria-label={label} style={style}>
    {index >= 0 && <span className="bitrate-resolution-highlight" aria-hidden="true" />}
    {options.map(tier => <button type="button" key={tier} role="radio" aria-checked={selected === tier} className={selected === tier ? 'selected' : ''} disabled={disabled} onClick={() => onSelect(tier)}>{TIER_LABELS[tier] ?? tier}</button>)}
  </div>;
}

/** The kinds of release a download can be, from leanest to largest (ReleaseTypeBands.kt on mobile). */
export const RELEASE_TYPES = ['compact', 'streaming', 'bluray_encode', 'remux'] as const;
export type ReleaseType = typeof RELEASE_TYPES[number];
const RELEASE_TYPE_LABELS: Record<ReleaseType, string> = { compact: 'Compact', streaming: 'Streaming', bluray_encode: 'Blu-ray encode', remux: 'Remux' };
const RELEASE_TYPE_FILES: Record<ReleaseType, string> = { compact: 'compact files', streaming: 'streaming files', bluray_encode: 'Blu-ray encodes', remux: 'remuxes' };

/** `upperKbps[i]` is where release type i typically ends; the last is where the scale ends. */
export type ReleaseBands = number[];

/** Where `kbps` sits on a scale of equal-width bands, 0 to 1, placed proportionally inside its band. */
export function releaseBandPosition(bands: ReleaseBands, kbps: number) {
  const width = 1 / bands.length;
  for (let index = 0; index < bands.length; index++) {
    const lower = index === 0 ? 0 : bands[index - 1];
    const upper = bands[index];
    if (kbps <= upper) return width * (index + Math.min(1, Math.max(0, (kbps - lower) / (upper - lower))));
  }
  return 1;
}

export type ReleaseSplit = { kept: ReleaseType[]; partial: ReleaseType | null; skipped: ReleaseType[] };

/** Which release types a limit of `limitKbps` keeps whole, cuts through, and skips. */
export function splitReleaseTypes(bands: ReleaseBands, limitKbps: number): ReleaseSplit {
  const lower = (index: number) => index === 0 ? 0 : bands[index - 1];
  const kept = RELEASE_TYPES.filter((_, index) => bands[index] <= limitKbps);
  const partial = RELEASE_TYPES.find((_, index) => lower(index) < limitKbps && limitKbps < bands[index]) ?? null;
  return { kept, partial, skipped: RELEASE_TYPES.filter(type => !kept.includes(type) && type !== partial) };
}

function joinWithAnd(items: string[]) {
  return items.length === 1 ? items[0] : `${items.slice(0, -1).join(', ')} and ${items[items.length - 1]}`;
}

/** "Keeps compact files and lighter streaming files · skips larger streaming files, Blu-ray encodes and remuxes." */
export function releaseTypeSummary(split: ReleaseSplit, describesHevc: boolean) {
  const kept = [...split.kept.map(type => RELEASE_TYPE_FILES[type]), ...(split.partial ? [`lighter ${RELEASE_TYPE_FILES[split.partial]}`] : [])];
  const skipped = [...(split.partial ? [`larger ${RELEASE_TYPE_FILES[split.partial]}`] : []), ...split.skipped.map(type => RELEASE_TYPE_FILES[type])];
  const keeps = skipped.length === 0 ? 'Keeps every release type, remuxes included' : kept.length === 0 ? null : `Keeps ${joinWithAnd(kept)}`;
  const skips = skipped.length === 0 ? null : kept.length === 0 ? 'Skips every release type' : `skips ${joinWithAnd(skipped)}`;
  const sentence = `${[keeps, skips].filter(Boolean).join(' · ')}.`;
  return describesHevc ? `For HEVC files: ${sentence}` : sentence;
}

/**
 * The bitrate limit drawn over the release types it keeps and skips: one band per type, filled up to
 * `keptKbps`. The solid marker is the H.264 limit; the hollow one, when `hevcLimitKbps` is set, is the
 * lower HEVC / AV1 limit. Only the bar's outer ends are rounded.
 */
export function ReleaseTypeScale({ bands, limitKbps, hevcLimitKbps, keptKbps }: { bands: ReleaseBands; limitKbps: number; hevcLimitKbps: number | null; keptKbps: number }) {
  const split = splitReleaseTypes(bands, keptKbps);
  const kept = releaseBandPosition(bands, keptKbps);
  const percent = (fraction: number) => `${fraction * 100}%`;
  // Markers are 4px wide and centred on their value, kept inside the bar at the ends.
  const markerLeft = (kbps: number) => `clamp(0px, calc(${percent(releaseBandPosition(bands, kbps))} - 2px), calc(100% - 4px))`;
  return <div className="release-type-scale" role="img" aria-label={releaseTypeSummary(split, false)}>
    <div className="release-type-track">
      {RELEASE_TYPES.map((type, index) => {
        // How much of this band (each a quarter of the scale) is kept, 0 to 1.
        const fill = Math.min(1, Math.max(0, kept * RELEASE_TYPES.length - index));
        // Clipped rather than resized, and offset per band, so the accent gradient runs across the whole bar.
        return <span key={type} className="release-type-band"><span className="release-type-band-fill"
          style={{ clipPath: `inset(0 ${(1 - fill) * 100}% 0 0)`, backgroundPosition: `${index / (RELEASE_TYPES.length - 1) * 100}% 0` }} /></span>;
      })}
      {hevcLimitKbps !== null && <i className="release-type-marker hollow" style={{ left: markerLeft(hevcLimitKbps) }} />}
      <i className="release-type-marker" style={{ left: markerLeft(limitKbps) }} />
    </div>
    <div className="release-type-labels">
      {RELEASE_TYPES.map(type => <span key={type} className={type === split.partial || split.kept.includes(type) ? 'included' : ''}>{RELEASE_TYPE_LABELS[type]}</span>)}
    </div>
  </div>;
}
