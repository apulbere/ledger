import { boot, showStorage } from './boot.js';
import { run } from './consumer.js';
import { customer, presets } from './postings.js';
import { apiFetch, rows, save } from './runtime.js';

const $ = (id) => document.getElementById(id);
const h = (tag, properties, ...children) => {
  const element = Object.assign(document.createElement(tag), properties);
  element.append(...children);
  return element;
};

const money = (minor, currency) => {
  const format = new Intl.NumberFormat('en', { style: 'currency', currency, currencyDisplay: 'code' });
  return format.format(minor / 10 ** format.resolvedOptions().maximumFractionDigits);
};
const utc = (timestamp) => timestamp.slice(0, 16).replace('T', ' ');

// Post a transaction

// A key the user typed is theirs: it stays until they change or clear it.
let ownKey = false;

/** Every posting, in the order they were recorded. */
const recorded = () => rows(`SELECT t.type, t.reference_id, t.description, t.occurred_at, t.metadata, t.entries FROM demo.event e
  JOIN journal.transaction t ON t.id = (e.key::json ->> 'id')::uuid WHERE e.topic = 'ledger.journal.transaction' ORDER BY e."offset"`);
const sum = (entries) => entries.reduce((total, e) => total + (e.direction === 'CREDIT' ? e.amount : -e.amount), 0);

/** What a preset goes on with: a card hold that is still open, a payment that cleared, what VISA is owed. Null if none. */
function basis(type) {
  const postings = recorded();
  const later = (hold, ...types) => postings.find((p) => p.reference_id === hold.reference_id && types.includes(p.type));
  const card = (matches) => {
    const hold = postings.findLast((p) => p.type === 'CARD_AUTHORIZATION' && p.entries[0].accountId === customer && matches(p));
    if (!hold) return null;
    const [{ amount, currency }] = hold.entries;
    const cleared = later(hold, 'CARD_CLEARING')?.entries.filter((e) => !e.bucket);
    return { referenceId: hold.reference_id, merchant: hold.metadata?.merchant ?? 'Card payment', currency, amount: cleared ? sum(cleared) : amount };
  };
  if (['CARD_CLEARING', 'PARTIAL_CLEARING', 'CARD_REVERSAL'].includes(type)) return card((p) => !later(p, 'CARD_CLEARING', 'CARD_REVERSAL'));
  if (type === 'CARD_REFUND') return card((p) => later(p, 'CARD_CLEARING') && !later(p, 'CARD_REFUND'));
  if (type === 'SCHEME_SETTLEMENT') {
    const amount = sum(postings.flatMap((p) => p.entries).filter((e) => e.accountId === 'int_SETTLEMENT_VISA' && e.currency === 'EUR'));
    return amount > 0 ? { amount } : null;
  }
  return {};
}

function renderPresets() {
  for (const button of $('presets').children) button.disabled = !basis(button.dataset.preset);
}

/** A new key per filled-in request, so posting it twice is a 409, as for a client that retries. */
function fill(type) {
  $('body').value = JSON.stringify(presets[type]({
    amount: 5730,
    currency: 'EUR',
    referenceId: `${{ TOP_UP: 'sepa-in', FX_CONVERSION: 'fx', SCHEME_SETTLEMENT: 'visa-settlement' }[type] ?? 'card'}-${Date.now().toString(36)}`,
    merchant: 'Corner Grocery',
    ...basis(type),
    occurredAt: new Date().toISOString(),
  }), null, 2);
  if (!ownKey) $('key').value = `demo-${Date.now().toString(36)}`;
}

async function post(key, body) {
  const response = await apiFetch('/journal/transactions',
    { method: 'POST', headers: { 'Idempotency-Key': key, 'Content-Type': 'application/json' }, body });
  const { status } = response;
  const answer = await response.text();
  $('status').textContent = status;
  $('status').className = `badge ${status < 400 ? 'good' : 'bad'}`;
  // An unexpected error is plain text.
  $('response').textContent = answer.startsWith('{') ? JSON.stringify(JSON.parse(answer), null, 2) : answer;
  if (status === 201) {
    renderPresets();
    renderPicture();
    $('picture').scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }
}

// How money moves

const purposes = {
  int_BANK_NOSTRO: 'our money at the bank',
  int_SETTLEMENT: 'to settle with the card scheme',
  int_INTERCHANGE: 'our income',
  int_FX_POSITION: 'our side of currency exchanges',
};
const buckets = { AVAILABLE: ['Customer, available', 'can be spent'], HELD: ['Customer, held', 'on hold'] };

/** Counts from one amount to the other while the bar moves. */
function countTo(element, before, after, text) {
  const start = performance.now();
  const show = (now) => {
    const time = Math.min(1, (now - start) / 800);
    element.textContent = text(Math.round(before + (after - before) * time * time * (3 - 2 * time)));
    if (time < 1) requestAnimationFrame(show);
  };
  show(matchMedia('(prefers-reduced-motion: reduce)').matches ? Infinity : start);
  return element;
}

/** The customer's latest postings, and the balances before and after one of them: the last, unless another is selected. */
function renderPicture(selected) {
  const postings = recorded();
  const customerOf = (p) => p.entries.find((e) => e.bucket)?.accountId;
  const shown = customerOf(postings.findLast(customerOf));
  const steps = [...postings.keys()].filter((i) => [shown, undefined].includes(customerOf(postings[i]))).slice(-6);
  const index = selected ?? steps.at(-1);
  const { entries, reference_id: reference } = postings[index];

  const key = (e) => `${e.currency} ${e.accountId} ${e.bucket}`;
  // The accounts of the whole payment: a card hold and its clearing have the same reference.
  const payment = postings.filter((p, i) => i === index || (reference && p.reference_id === reference)).flatMap((p) => p.entries);
  const list = [...new Set(payment.map((e) => e.currency))].flatMap((currency) => payment.filter((e) => e.currency === currency))
    .filter((e, i, all) => all.findIndex((other) => key(other) === key(e)) === i);
  const balance = (account, count) => sum(postings.slice(0, count).flatMap((p) => p.entries).filter((e) => key(e) === key(account)));

  $('accounts').replaceChildren(...list.map((account, i) => {
    const { accountId, bucket, currency } = account;
    const [name, purpose] = buckets[bucket] ?? [accountId, purposes[Object.keys(purposes).find((prefix) => accountId.startsWith(prefix))] ?? 'internal'];
    // One scale per currency, for all the listed postings.
    const scale = Math.max(1, ...list.filter((a) => a.currency === currency)
      .flatMap((a) => [steps[0], ...steps.map((step) => step + 1)].map((count) => Math.abs(balance(a, count)))));
    const [before, after] = [balance(account, index), balance(account, index + 1)];
    const width = (minor) => `${Math.min(100, (Math.abs(minor) / scale) * 100)}%`;
    const text = (minor) => (bucket || minor === 0 ? money(minor, currency) : `${money(Math.abs(minor), currency)} ${minor < 0 ? 'debit' : 'credit'}`);
    const moves = entries.filter((e) => key(e) === key(account));
    const touched = list.flatMap((a, at) => (a.currency === currency && entries.some((e) => key(e) === key(a)) ? [at] : []));
    const line = `line${i > touched[0] && i <= touched.at(-1) ? ' up' : ''}${i >= touched[0] && i < touched.at(-1) ? ' down' : ''}`;
    return h('div', { className: 'account' },
      h('div', {}, h('strong', {}, ...name.split(/(?<=_)/).flatMap((part) => [part, h('wbr')])), h('small', {}, bucket && accountId !== shown ? accountId : purpose)),
      h('div', {},
        h('div', { className: `bar${bucket ? ' customer' : ''}` }, h('i', { style: `--before: ${width(before)}; --after: ${width(after)}` })),
        countTo(h('b', {}), before, after, text), ...(before === after ? [] : [' ', h('s', {}, text(before))])),
      h('div', { className: 'moves' }, ...moves.map((e) => h('div', {}, `${e.direction === 'DEBIT' ? 'Debit' : 'Credit'} ${money(e.amount, currency)}`))),
      h('div', { className: line }, ...moves.map((e) => h('i', { className: e.direction.toLowerCase() }))));
  }));
  $('steps').replaceChildren(...steps.toReversed().map((i) => h('li', {}, h('button',
    { type: 'button', ariaCurrent: i === index ? 'step' : null, onclick: () => { renderPicture(i); $('steps').querySelector('[aria-current]').focus(); } },
    h('small', {}, utc(postings[i].occurred_at).slice(5)), postings[i].description ?? postings[i].type))));
}

// Search, through the query API

const query = async (path, parameters) => {
  const search = new URLSearchParams(Object.entries(parameters).filter(([, value]) => value));
  const url = search.size > 0 ? `${path}?${search}` : path;
  const response = await apiFetch(url);
  const answer = await response.json();
  if (!response.ok) throw new Error(answer.detail);
  return answer;
};
const midnight = (date) => date && `${date}T00:00:00Z`;
const message = (text) => $('found').replaceChildren(h('tr', {}, h('td', { colSpan: 4 }, text)));

// As last submitted: the live refresh must not pick up half-typed filters.
let searched;
let page = {};
const limit = 5;

async function renderSearch() {
  // Suggestions only: a type can be any name.
  $('types').replaceChildren(...rows('SELECT DISTINCT type FROM query.transaction ORDER BY 1').map(({ type }) => h('option', { value: type })));
  const { accountId, referenceId, type, currency, occurredFrom, occurredTo } = searched;
  try {
    const { items, nextCursor } = referenceId
      ? await query('/query/transactions', { referenceId, limit, cursor: page.cursor })
      : await query(`/query/accounts/${encodeURIComponent(accountId)}/transactions`,
        { type, currency, occurredFrom: midnight(occurredFrom), occurredTo: midnight(occurredTo), limit, cursor: page.cursor });
    page.next = nextCursor;
    $('found').replaceChildren(...items.map((p) => h('tr', {},
      ...[utc(p.occurredAt), p.type, p.referenceId ?? ''].map((text) => h('td', {}, text)),
      h('td', {}, ...p.entries.map((e) => h('div', {},
        `${e.direction} ${e.accountId}${e.bucket ? ` ${e.bucket}` : ''} ${money(e.amount, e.currency)}`))))));
    if (items.length === 0) message('No postings match.');
  } catch (error) {
    page.next = null;
    message(error.message);
  }
  $('next').disabled = !page.next;
}

/** Adds the accounts recorded since, and keeps what is selected. */
function renderAccounts() {
  const ids = rows('SELECT DISTINCT account_id FROM query.transaction_entry ORDER BY 1').map((account) => account.account_id);
  const select = $('search').elements.accountId;
  const listed = new Set([...select.options].map((option) => option.value));
  select.append(...ids.filter((id) => !listed.has(id)).map((id) => h('option', { value: id }, id)));
}

function render() {
  renderAccounts();
  showStorage();
  renderSearch();
}

// Start

if (await boot()) {
  renderAccounts();
  renderPresets();
  renderPicture();

  $('presets').addEventListener('click', (event) => event.target.dataset.preset && fill(event.target.dataset.preset));
  $('key').addEventListener('input', () => { ownKey = $('key').value !== ''; });
  $('post').addEventListener('submit', (event) => { event.preventDefault(); post($('key').value, $('body').value); });
  $('search').addEventListener('submit', (event) => { event.preventDefault(); searched = Object.fromEntries(new FormData($('search'))); page = {}; renderSearch(); });
  $('next').addEventListener('click', () => { page = { cursor: page.next }; renderSearch(); });

  searched = Object.fromEntries(new FormData($('search')));
  fill('TOP_UP');
  run(() => { render(); save(); });
  render();
  $('demo').hidden = false;
}
