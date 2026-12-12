import type { SubtitleAutoSyncPreferences } from '../../generated/contract';

// Kotlin AutoSyncPreferencesRepository.syncToleranceOptionsMs; the row cycles through them like Compose.
const TOLERANCE_OPTIONS_MS = [0, 100, 200, 300, 400, 500];

export function SubtitleAutoSyncSettings({ preferences, preferredLanguage, onChange }: {
  preferences: SubtitleAutoSyncPreferences;
  preferredLanguage: string;
  onChange: (key: string, value: unknown) => void;
}) {
  const available = Boolean(preferredLanguage) && !['none', 'forced'].includes(preferredLanguage);
  return <>
    <div className="settings-control-row"><span className="settings-control-copy"><strong>Subtitle auto sync</strong><span>Align external subtitles to the video. Choose a preferred subtitle language to enable this.</span></span>
      <label className="switch"><input aria-label="Subtitle auto sync" type="checkbox" checked={preferences.enabled} disabled={!available} onChange={event => onChange('subtitleAutoSyncEnabled', event.target.checked)} /><span /></label>
    </div>
    {preferences.enabled && <>
      <div className="settings-control-row"><span className="settings-control-copy"><strong>Thorough subtitle search</strong><span>Keep searching for a stronger match. Turn off to stop at the first reliable match.</span></span>
        <label className="switch"><input aria-label="Thorough subtitle search" type="checkbox" checked={preferences.aggressiveMode} onChange={event => onChange('subtitleAutoSyncAggressiveMode', event.target.checked)} /><span /></label>
      </div>
      <button type="button" className="settings-control-row settings-cycle-row" aria-label="Auto Sync Tolerance" onClick={() => {
        const index = TOLERANCE_OPTIONS_MS.indexOf(preferences.toleranceMs);
        onChange('subtitleAutoSyncToleranceMs', TOLERANCE_OPTIONS_MS[(index + 1) % TOLERANCE_OPTIONS_MS.length]);
      }}><span className="settings-control-copy"><strong>Auto Sync Tolerance: {preferences.toleranceMs > 0 ? `${preferences.toleranceMs} ms` : 'Off'}</strong><span>Keep the original subtitle timing when the sync would move it by no more than this. Click to change.</span></span></button>
    </>}
  </>;
}
