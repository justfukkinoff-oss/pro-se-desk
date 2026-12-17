const DB_NAME = 'prosedesk';
const DB_VERSION = 1;

export const STORES = [
  'cases',
  'documents',
  'assets',
  'chunks',
  'deadlines',
  'tasks',
  'events',
  'issues',
  'exhibits',
  'memories',
  'messages',
  'providers',
  'servers',
  'settings',
] as const;

export type StoreName = (typeof STORES)[number];
const NO_CASE_INDEX: StoreName[] = ['cases', 'providers', 'servers', 'settings'];

let dbPromise: Promise<IDBDatabase> | null = null;

export function openDB(): Promise<IDBDatabase> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      for (const name of STORES) {
        const store = db.objectStoreNames.contains(name)
          ? req.transaction!.objectStore(name)
          : db.createObjectStore(name, { keyPath: 'id' });
        if (!NO_CASE_INDEX.includes(name) && !store.indexNames.contains('caseId')) {
          store.createIndex('caseId', 'caseId', { unique: false });
        }
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
  return dbPromise;
}

function tx(db: IDBDatabase, store: StoreName, mode: IDBTransactionMode) {
  return db.transaction(store, mode).objectStore(store);
}

function wrap<T>(req: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function put<T extends { id?: string }>(store: StoreName, value: T): Promise<T> {
  const db = await openDB();
  const key = (value as { id?: string }).id;
  if (!key) (value as { id?: string }).id = newId();
  await wrap(tx(db, store, 'readwrite').put(value));
  return value;
}

export async function bulkPut<T>(store: StoreName, values: T[]): Promise<void> {
  if (!values.length) return;
  const db = await openDB();
  const os = tx(db, store, 'readwrite');
  await Promise.all(values.map((v) => wrap(os.put(v))));
}

export async function get<T>(store: StoreName, id: string): Promise<T | undefined> {
  const db = await openDB();
  return wrap<T | undefined>(tx(db, store, 'readonly').get(id) as IDBRequest<T | undefined>);
}

export async function all<T>(store: StoreName): Promise<T[]> {
  const db = await openDB();
  return wrap<T[]>(tx(db, store, 'readonly').getAll() as IDBRequest<T[]>);
}

export async function byCase<T>(store: StoreName, caseId: string): Promise<T[]> {
  const db = await openDB();
  const os = tx(db, store, 'readonly');
  if (!os.indexNames.contains('caseId')) return all<T>(store);
  return wrap<T[]>(os.index('caseId').getAll(caseId) as IDBRequest<T[]>);
}

export async function remove(store: StoreName, id: string): Promise<void> {
  const db = await openDB();
  await wrap(tx(db, store, 'readwrite').delete(id));
}

export async function removeByCase(store: StoreName, caseId: string): Promise<void> {
  const rows = await byCase<{ id: string }>(store, caseId);
  const db = await openDB();
  const os = tx(db, store, 'readwrite');
  await Promise.all(rows.map((r) => wrap(os.delete(r.id))));
}

export async function clearStore(store: StoreName): Promise<void> {
  const db = await openDB();
  await wrap(tx(db, store, 'readwrite').clear());
}

export async function count(store: StoreName): Promise<number> {
  const db = await openDB();
  return wrap(tx(db, store, 'readonly').count());
}

export function newId(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return crypto.randomUUID();
  return 'id-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10);
}

export async function estimateStorage(): Promise<{ usage: number; quota: number }> {
  try {
    const est = await navigator.storage?.estimate?.();
    return { usage: est?.usage ?? 0, quota: est?.quota ?? 0 };
  } catch {
    return { usage: 0, quota: 0 };
  }
}

export async function requestPersistence(): Promise<boolean> {
  try {
    if (!navigator.storage?.persist) return false;
    return await navigator.storage.persist();
  } catch {
    return false;
  }
}
