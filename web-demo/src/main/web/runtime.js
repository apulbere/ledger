// Starts Postgres and Java in the page, and is the only way to them. Every call is synchronous and runs to its end,
// so no two of them can meet inside a transaction. PGlite's own async API is used only before Java starts, and to save.
import { PGlite } from './pglite/index.js';

/** Web Image needs WebAssembly garbage collection and exception handling: the smallest modules that use them. */
export const supported = () => typeof WebAssembly === 'object'
  && [
    [0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0],
    [0, 97, 115, 109, 1, 0, 0, 0, 1, 4, 1, 96, 0, 0, 3, 2, 1, 0, 10, 8, 1, 6, 0, 31, 64, 0, 11, 11],
  ].every((module) => WebAssembly.validate(new Uint8Array(module)));

const STORED = 'ledger-demo-';

let db;
/** Whether the database outlives the page, in IndexedDB; if not, why. */
export const storage = { saved: false, reason: '' };
// The save under way. PGlite copies its files, so nothing may write until it is done.
let saving = null;

export const idle = async () => { while (saving) await saving; };
export const isSaving = () => saving !== null;

/** Copies the database to IndexedDB, in the background. */
export function save() {
  if (!storage.saved || saving) return;
  saving = db.syncToFs()
    .catch((error) => Object.assign(storage, { saved: false, reason: `saving failed: ${error.message}` }))
    .finally(() => { saving = null; });
}

/** Deletes what is saved and starts over. The page that opens next does it, once this one has let go. */
export function reset() {
  sessionStorage.setItem('ledger-reset', 'true');
  location.reload();
}

/** Only one tab may use the stored database. Held until the page closes; waits a moment for a page being left. */
const lock = () => new Promise((resolve, reject) => {
  if (!navigator.locks) throw new Error('this address is not https or localhost');
  navigator.locks.request('ledger-demo', { signal: AbortSignal.timeout(1000) }, () => {
    resolve();
    return new Promise(() => {});
  }).catch(() => reject(new Error('the demo is already open in another tab')));
});

/** The stored database for these scripts. Other versions' are deleted: a demo has no upgrades. */
async function openStored(scripts) {
  await lock();
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(scripts)));
  const name = STORED + [...digest.slice(0, 6)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
  const startOver = sessionStorage.getItem('ledger-reset') !== null;
  sessionStorage.removeItem('ledger-reset');
  for (const { name: stored } of await indexedDB.databases()) {
    if (stored.startsWith(`/pglite/${STORED}`) && (startOver || stored !== `/pglite/${name}`)) {
      await new Promise((resolve, reject) => {
        Object.assign(indexedDB.deleteDatabase(stored), { onsuccess: resolve, onerror: reject });
      });
    }
  }
  return PGlite.create(`idb://${name}`);
}

export async function start(step) {
  step('Starting Postgres');
  const scripts = (await Promise.all(['migrations.sql', 'demo.sql'].map(async (script) => {
    const response = await fetch(script);
    if (!response.ok) throw new Error(`${script}: ${response.status}`);
    return response.text();
  }))).join('\n');
  try {
    db = await openStored(scripts);
    storage.saved = true;
  } catch (error) {
    storage.reason = error.message;
    db = await PGlite.create();
  }
  const { rows: [{ empty }] } = await db.query("SELECT to_regnamespace('demo') IS NULL AS empty");
  if (empty) {
    step('Applying the migrations of both services');
    // One script, so one transaction: a page closed half-way leaves an empty database.
    await db.exec(scripts);
  }

  // Postgres wire protocol from pgjdbc. Bytes cross between Java and JS as strings, one char per byte.
  globalThis.pgliteWire = (messages) => {
    const request = new Uint8Array(messages.length);
    for (let i = 0; i < messages.length; i++) request[i] = messages.charCodeAt(i);
    const answer = db.execProtocolRawSync(request);
    let text = '';
    for (let i = 0; i < answer.length; i += 8192) text += String.fromCharCode.apply(null, answer.subarray(i, i + 8192));
    return text;
  };

  step('Loading the Java services');
  await new Promise((resolve, reject) => {
    // Java's main sets this once it runs.
    Object.defineProperty(globalThis, 'ledgerJava', {
      configurable: true,
      set: (value) => {
        Object.defineProperty(globalThis, 'ledgerJava', { value });
        resolve();
      },
    });
    const script = document.createElement('script');
    script.src = 'ledger.js';
    script.onerror = () => reject(new Error('ledger.js did not load'));
    globalThis.addEventListener('unhandledrejection', (event) => reject(event.reason), { once: true });
    document.head.append(script);
  });
}

function java(operation, argument) {
  const answer = globalThis.ledgerJava(operation, argument);
  if (answer.startsWith('FAILED ')) throw new Error(answer.slice(7));
  return answer;
}

/** Runs one statement and returns the first column of its first row. Reads only: see write. */
export const sql = (statement) => java('sql', statement);

export async function write(statement) {
  await idle();
  const answer = sql(statement);
  save();
  return answer;
}

export const rows = (select) => JSON.parse(sql(`SELECT coalesce(json_agg(r), '[]') FROM (${select}) r`));

/** Handles the topic's next record. Returns whether there was one. */
export const consume = (topic, crash) => java('consume', JSON.stringify({ topic, crash })) === 'true';

/** Stands in for fetch: the gateway's paths, answered by the services' own controllers in this page. */
export async function apiFetch(url, { method = 'GET', headers, body } = {}) {
  const { pathname, search } = new URL(url, location.origin);
  let status = 500;
  let type = 'text/plain';
  let text;
  await idle();
  try {
    const answer = java('http', JSON.stringify({
      method, uri: pathname + search, headers: Object.fromEntries(new Headers(headers)), body: body ?? '',
    }));
    const end = answer.indexOf('\n');
    status = Number(answer.slice(0, 3));
    type = answer.slice(4, end);
    text = answer.slice(end + 1);
  } catch (error) {
    text = error.message;
  }
  if (method !== 'GET') save();
  return new Response(text, { status, headers: { 'Content-Type': type } });
}
