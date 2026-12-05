import { expect, it } from 'vitest';
import { releaseBandPosition, releaseTypeSummary, splitReleaseTypes } from './BitrateControls';

const fhd = [4000, 10000, 20000, 40000];

it('gives each release type an equal quarter of the scale', () => {
  expect(releaseBandPosition(fhd, 0)).toBe(0);
  expect(releaseBandPosition(fhd, 4000)).toBe(0.25);
  expect(releaseBandPosition(fhd, 7000)).toBe(0.375);
  expect(releaseBandPosition(fhd, 90000)).toBe(1);
});

it('keeps a band whole when the limit sits on its edge', () => {
  expect(splitReleaseTypes(fhd, 10000)).toEqual({ kept: ['compact', 'streaming'], partial: null, skipped: ['bluray_encode', 'remux'] });
});

it('words every case of the summary', () => {
  expect(releaseTypeSummary(splitReleaseTypes(fhd, 50000), false)).toBe('Keeps every release type, remuxes included.');
  expect(releaseTypeSummary(splitReleaseTypes(fhd, 2000), false)).toBe('Keeps lighter compact files · skips larger compact files, streaming files, Blu-ray encodes and remuxes.');
  expect(releaseTypeSummary(splitReleaseTypes(fhd, 12000), true)).toBe('For HEVC files: Keeps compact files, streaming files and lighter Blu-ray encodes · skips larger Blu-ray encodes and remuxes.');
});
