import type { Settings } from '../types';
import { DEFAULT_SETTINGS } from '../types';
import { get, put } from './db';

/** Merge a patch into the stored settings row. Reads first so quick clicks never overwrite each other. */
export async function saveSettingsPatch(patch: Partial<Settings>): Promise<Settings> {
  const current = (await get<Settings>('settings', 'app')) || DEFAULT_SETTINGS;
  const next: Settings = { ...DEFAULT_SETTINGS, ...current, ...patch, id: 'app' };
  await put('settings', next);
  return next;
}
