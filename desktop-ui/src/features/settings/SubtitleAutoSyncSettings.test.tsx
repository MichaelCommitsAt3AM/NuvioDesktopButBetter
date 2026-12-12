import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { SubtitleAutoSyncSettings } from './SubtitleAutoSyncSettings';

afterEach(cleanup);

it('gates auto sync on subtitle language and shows advanced controls only when enabled', () => {
  const onChange = vi.fn();
  const { rerender } = render(<SubtitleAutoSyncSettings preferences={{ enabled: false, aggressiveMode: true, toleranceMs: 0 }} preferredLanguage="none" onChange={onChange} />);
  expect(screen.getByLabelText('Subtitle auto sync')).toBeDisabled();
  expect(screen.queryByLabelText('Auto Sync Tolerance')).toBeNull();
  rerender(<SubtitleAutoSyncSettings preferences={{ enabled: false, aggressiveMode: true, toleranceMs: 0 }} preferredLanguage="en" onChange={onChange} />);
  fireEvent.click(screen.getByLabelText('Subtitle auto sync'));
  expect(onChange).toHaveBeenLastCalledWith('subtitleAutoSyncEnabled', true);
});

it('sends typed mode and tolerance preferences to Kotlin and reflects profile changes', () => {
  const onChange = vi.fn();
  const { rerender } = render(<SubtitleAutoSyncSettings preferences={{ enabled: true, aggressiveMode: true, toleranceMs: 100 }} preferredLanguage="device" onChange={onChange} />);
  fireEvent.click(screen.getByLabelText('Thorough subtitle search'));
  expect(onChange).toHaveBeenLastCalledWith('subtitleAutoSyncAggressiveMode', false);
  // Like Compose, clicking the row steps to the next tolerance and wraps from 500 ms to Off.
  expect(screen.getByLabelText('Auto Sync Tolerance')).toHaveTextContent('Auto Sync Tolerance: 100 ms');
  fireEvent.click(screen.getByLabelText('Auto Sync Tolerance'));
  expect(onChange).toHaveBeenLastCalledWith('subtitleAutoSyncToleranceMs', 200);
  rerender(<SubtitleAutoSyncSettings preferences={{ enabled: true, aggressiveMode: true, toleranceMs: 500 }} preferredLanguage="device" onChange={onChange} />);
  fireEvent.click(screen.getByLabelText('Auto Sync Tolerance'));
  expect(onChange).toHaveBeenLastCalledWith('subtitleAutoSyncToleranceMs', 0);
  rerender(<SubtitleAutoSyncSettings preferences={{ enabled: true, aggressiveMode: true, toleranceMs: 0 }} preferredLanguage="device" onChange={onChange} />);
  expect(screen.getByLabelText('Auto Sync Tolerance')).toHaveTextContent('Auto Sync Tolerance: Off');
  rerender(<SubtitleAutoSyncSettings preferences={{ enabled: false, aggressiveMode: false, toleranceMs: 0 }} preferredLanguage="forced" onChange={onChange} />);
  expect(screen.getByLabelText('Subtitle auto sync')).not.toBeChecked();
  expect(screen.getByLabelText('Subtitle auto sync')).toBeDisabled();
  expect(screen.queryByLabelText('Auto Sync Tolerance')).toBeNull();
});
