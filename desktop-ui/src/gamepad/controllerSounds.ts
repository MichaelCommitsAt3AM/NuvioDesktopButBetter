/**
 * Upstream's controller feedback sounds (composeApp desktopMain resources,
 * served from /sounds/controller). Kotlin plays them at -15 dB, about 0.18.
 */
export type ControllerSound = 'navigate' | 'select' | 'back';

const VOLUME = 0.18;
const clips = new Map<ControllerSound, HTMLAudioElement>();
// Mirrors Kotlin's ControllerSoundSettings ("Controller & Keyboard Sounds"); on by default.
let enabled = true;

export function setControllerSoundsEnabled(value: boolean) {
  enabled = value;
}

/** Reads the saved preference once the bridge is up; sounds stay on if it cannot be read. */
export async function loadControllerSoundPreference() {
  try {
    const { call } = await import('../bridge');
    const snapshot = await call<{ controllerSoundsEnabled?: boolean }>('advanced.snapshot');
    if (typeof snapshot?.controllerSoundsEnabled === 'boolean') enabled = snapshot.controllerSoundsEnabled;
  } catch { /* Keep the default. */ }
}

export function playControllerSound(sound: ControllerSound) {
  if (!enabled || typeof Audio === 'undefined') return;
  try {
    let clip = clips.get(sound);
    if (!clip) { clip = new Audio(`/sounds/controller/${sound}.wav`); clip.volume = VOLUME; clips.set(sound, clip); }
    clip.currentTime = 0;
    void clip.play()?.catch(() => {});
  } catch { /* Sound is optional feedback. */ }
}
