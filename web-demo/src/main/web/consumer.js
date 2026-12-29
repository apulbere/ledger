import { consume, isSaving } from './runtime.js';

const topics = ['ledger.journal.transaction', 'ledger.journal.balance'].map((name) => ({ name, failures: 0, retryAt: 0 }));

export const consumer = { paused: false, crashNext: false };

export function drain() {
  let any = false;
  for (const topic of topics) {
    while (!consumer.paused && performance.now() >= topic.retryAt) {
      try {
        if (!consume(topic.name, consumer.crashNext)) break;
        any = true;
        topic.failures = 0;
        if (consumer.crashNext) Object.assign(consumer, { paused: true, crashNext: false });
      } catch (error) {
        topic.retryAt = performance.now() + Math.min(1000 * 2 ** topic.failures++, 60_000);
        console.warn(`${topic.name}: ${error.message}`);
      }
    }
  }
  return any;
}

export function run(changed) {
  setInterval(() => { if (!isSaving() && drain()) changed(); }, 150);
}
