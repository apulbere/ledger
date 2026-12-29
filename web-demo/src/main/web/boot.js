// Starts the demo on both pages: Postgres, Java and, on a first visit, the sample data.
import { consumer, drain } from './consumer.js';
import './header.js';
import { seed } from './postings.js';
import { apiFetch, save, sql, start, storage, supported, write } from './runtime.js';

export const showStorage = () => {
  document.getElementById('storage').textContent = storage.saved ? '' : `Your data is not saved: ${storage.reason}.`;
};

async function postSamples() {
  // Saved once at the end, not after every posting.
  const { saved } = storage;
  storage.saved = false;
  for (const [i, body] of seed().entries()) {
    const response = await apiFetch('/journal/transactions',
      { method: 'POST', headers: { 'Idempotency-Key': `seed-${i + 1}`, 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
    // A page closed while it was seeding has some of them.
    if (response.status !== 201 && response.status !== 409) throw new Error(`sample posting ${i + 1}: ${await response.text()}`);
  }
  drain();
  storage.saved = saved;
  save();
}

/** Returns whether the demo runs. */
export async function boot() {
  const status = document.getElementById('boot');
  const fail = (text) => Object.assign(status, { className: 'failed', textContent: text });
  if (!supported()) {
    fail('This browser cannot run the demo. It needs WebAssembly garbage collection and exception handling, '
      + 'which current versions of Chrome, Edge, Firefox and Safari have.');
    return false;
  }
  const step = (text) => { status.textContent = `${text}…`; };
  try {
    await start(step);
    if (sql('SELECT count(*) FROM demo.consumer_offset WHERE next_offset > 0') === '0') {
      step('Posting sample data');
      // Lets the browser paint that before the work blocks it.
      await new Promise((resolve) => { setTimeout(resolve, 20); });
      await postSamples();
    }
  } catch (error) {
    fail(`The demo could not start: ${error.message}`);
    throw error;
  }
  showStorage();
  // For the tests and the console.
  globalThis.ledgerDemo = { fetch: apiFetch, sql: write, consumer };
  status.hidden = true;
  return true;
}
