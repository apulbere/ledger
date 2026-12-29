import { expect, test as base } from '@playwright/test';

const CUSTOMER = 'cus_10000000000000000000000000';

const started = async (page) => {
  await page.locator('#boot[hidden], #boot.failed').waitFor({ state: 'attached', timeout: 20_000 });
  expect(await page.locator('#boot.failed').allTextContents()).toEqual([]);
};

/** The page, started and caught up. Every test also fails on a console error or a request to another origin. */
const test = base.extend({
  demo: async ({ page, baseURL }, use) => {
    const errors = [];
    const elsewhere = [];
    page.on('console', (message) => message.type() === 'error' && errors.push(message.text()));
    page.on('pageerror', (error) => errors.push(String(error)));
    page.on('request', (request) => {
      if (!/^(data|blob):/.test(request.url()) && !request.url().startsWith(baseURL)) elsewhere.push(request.url());
    });
    await page.goto('./');
    await started(page);

    const sql = (statement) => page.evaluate((s) => globalThis.ledgerDemo.sql(s), statement);
    await use({
      page,
      sql,
      api: (url, init) => page.evaluate(async ([u, i]) => {
        const response = await globalThis.ledgerDemo.fetch(u, i);
        return { status: response.status, body: await response.json() };
      }, [url, init]),
      consumer: (state) => page.evaluate((s) => Object.assign(globalThis.ledgerDemo.consumer, s), state),
      lag: async (topic = '%') => Number(await sql(`SELECT (SELECT count(*) FROM demo.event WHERE topic LIKE '${topic}')
        - (SELECT sum(next_offset) FROM demo.consumer_offset WHERE topic LIKE '${topic}')`)),
      // Contents of every query table, whatever the row order.
      projections: () => sql(['transaction', 'account_transaction', 'transaction_entry', 'balance_version']
        .map((table) => `(SELECT md5(string_agg(t::text, '|' ORDER BY t::text)) FROM query.${table} t)`)
        .join(" || ' ' || ").replace(/^/, 'SELECT ')),
      journal: () => sql(`SELECT (SELECT count(*) FROM journal.transaction) || ' ' || (SELECT count(*) FROM demo.event) || ' '
        || (SELECT md5(string_agg(b::text, '|' ORDER BY b::text)) FROM journal.balance b)`),
      available: async () => Number(await sql(`SELECT available_credit - available_debit FROM query.balance_version
        WHERE account_id = '${CUSTOMER}' AND currency = 'EUR' ORDER BY version DESC LIMIT 1`)),
    });
    expect(errors).toEqual([]);
    expect(elsewhere).toEqual([]);
  },
});

const POSTINGS = 'ledger.journal.transaction';
const BALANCES = 'ledger.journal.balance';

const button = (page, name) => page.getByRole('button', { name, exact: true });

/** Posts a preset and returns the answer. */
async function post(page, preset) {
  await button(page, preset).click();
  await button(page, 'Post').click();
  await expect(page.locator('#status')).toHaveText('201');
  return JSON.parse(await page.locator('#response').textContent());
}

test('1. a valid posting returns 201, reaches search, balances and totals, and survives a reload', { tag: '@every-browser' }, async ({ demo }) => {
  const { page } = demo;
  const before = await demo.available();
  const totals = async () => (await demo.api(`/query/totals?accountId=${CUSTOMER}`)).body.items.find((t) => t.type === 'TOP_UP' && t.currency === 'EUR');
  const totalBefore = await totals();

  const posted = await post(page, 'Top-up');
  await expect(page.locator('#steps [aria-current]')).toContainText('Top-up: bank transfer');
  await expect(page.locator('.account', { hasText: 'Customer, available' })).toContainText('Credit EUR 57.30');

  await expect.poll(demo.lag).toBe(0);
  const found = await demo.api(`/query/accounts/${CUSTOMER}/transactions?type=TOP_UP&limit=1`);
  expect(found.status).toBe(200);
  expect(found.body.items[0]).toEqual(posted);
  expect(found.body.nextCursor).toBeTruthy();
  expect(await demo.available()).toBe(before + 5_730);
  expect(await totals()).toEqual({ ...totalBefore, postingCount: totalBefore.postingCount + 1, credits: totalBefore.credits + 5_730 });

  await expect(page.locator('#found tr').first()).toContainText(posted.referenceId);

  await page.waitForTimeout(500);
  await page.reload();
  await started(page);
  expect((await demo.api(`/query/transactions?referenceId=${posted.referenceId}`)).body.items).toEqual([posted]);
});

test('2. a reused idempotency key returns 409 and changes nothing', async ({ demo }) => {
  const { page } = demo;
  await post(page, 'Card hold');
  const before = await demo.journal();
  await button(page, 'Post').click();
  await expect(page.locator('#status')).toHaveText('409');
  expect(JSON.parse(await page.locator('#response').textContent())).toEqual({
    title: 'Conflict',
    status: 409,
    detail: 'A posting with this Idempotency-Key is already recorded',
    instance: '/transactions',
    code: 'IDEMPOTENCY_KEY_REUSED',
  });
  expect(await demo.journal()).toBe(before);
});

test('3. an unbalanced posting returns 422 with the problem body of the service', async ({ demo }) => {
  const { page } = demo;
  const before = await demo.journal();
  await button(page, 'Top-up').click();
  const body = page.locator('#body');
  await body.fill((await body.inputValue()).replace('5730', '5729'));
  await button(page, 'Post').click();
  await expect(page.locator('#status')).toHaveText('422');
  expect(JSON.parse(await page.locator('#response').textContent())).toEqual({
    title: 'Unprocessable Content',
    status: 422,
    detail: 'EUR debits 5730 do not equal credits 5729',
    instance: '/transactions',
    code: 'UNBALANCED',
    currency: 'EUR',
    debits: 5730,
    credits: 5729,
  });
  expect(await demo.journal()).toBe(before);
});

test('4. journal.transaction rejects updates and deletes', async ({ demo }) => {
  const before = await demo.journal();
  await expect(demo.sql('DELETE FROM journal.transaction')).rejects.toThrow('append-only: DELETE rejected');
  await expect(demo.sql("UPDATE journal.transaction SET type = 'OTHER'")).rejects.toThrow('append-only: UPDATE rejected');
  expect(await demo.journal()).toBe(before);
});

/** Posts a top-up and crashes the consumer on it. Returns the posting's reference. */
async function crash(demo) {
  const { page } = demo;
  await demo.consumer({ crashNext: true });
  const { referenceId } = await post(page, 'Top-up');
  await expect.poll(() => page.evaluate(() => globalThis.ledgerDemo.consumer.paused)).toBe(true);
  return referenceId;
}

test('5. pausing the consumer makes the lag grow, resuming brings it to 0', async ({ demo }) => {
  const { page } = demo;
  await demo.consumer({ paused: true });
  for (const lag of [1, 2, 3]) {
    await post(page, 'Card hold');
    await expect.poll(() => demo.lag(POSTINGS)).toBe(lag);
    expect(await demo.lag(BALANCES)).toBe(lag);
  }
  await page.waitForTimeout(500);
  expect(await demo.lag()).toBe(6);
  await demo.consumer({ paused: false });
  await expect.poll(demo.lag).toBe(0);
});

test('6. a crash before the offset is saved redelivers without double counting', async ({ demo }) => {
  const { page } = demo;
  const before = await demo.available();
  const referenceId = await crash(demo);
  // The posting is in the query tables, but its offset is not saved.
  expect((await demo.api(`/query/transactions?referenceId=${referenceId}`)).body.items).toHaveLength(1);
  expect(await demo.lag(POSTINGS)).toBe(1);

  await demo.consumer({ paused: false });
  await expect.poll(demo.lag).toBe(0);
  expect((await demo.api(`/query/transactions?referenceId=${referenceId}`)).body.items).toHaveLength(1);
  expect(await demo.sql(`SELECT count(*) FROM query.transaction_entry e JOIN query.transaction t ON t.id = e.transaction_id
    WHERE t.reference_id = '${referenceId}'`)).toBe('2');
  expect(await demo.available()).toBe(before + 5_730);
  await expect(page.locator('#found tr').first()).toContainText(referenceId);
});

test('7. a replay from offset 0 rebuilds identical query tables', async ({ demo }) => {
  const before = await demo.projections();
  await demo.consumer({ paused: true });
  await demo.sql(`TRUNCATE query.transaction, query.account_transaction, query.transaction_entry, query.balance_version;
    UPDATE demo.consumer_offset SET next_offset = 0`);
  expect(await demo.sql('SELECT count(*) FROM query.transaction')).toBe('0');
  expect(await demo.lag()).toBe(Number(await demo.sql('SELECT count(*) FROM demo.event')));
  await demo.consumer({ paused: false });
  await expect.poll(demo.lag, { timeout: 15_000 }).toBe(0);
  expect(await demo.projections()).toBe(before);
});

test('8. debits equal credits per currency across all accounts', async ({ demo }) => {
  await post(demo.page, 'Currency exchange');
  await expect.poll(demo.lag).toBe(0);

  const sums = {};
  for (const accountType of ['CUSTOMER', 'INTERNAL']) {
    for (const { currency, debits, credits } of (await demo.api(`/query/totals?accountType=${accountType}`)).body.items) {
      sums[currency] ??= { debits: 0, credits: 0 };
      sums[currency].debits += debits;
      sums[currency].credits += credits;
    }
  }
  expect(Object.keys(sums).sort()).toEqual(['EUR', 'USD']);
  for (const { debits, credits } of Object.values(sums)) {
    expect(debits).toBeGreaterThan(0);
    expect(debits).toBe(credits);
  }
});

// 9, no other origin and no console errors, is checked by the fixture in every test.

test('the Swagger page posts and searches on the same data', async ({ demo }) => {
  const { page } = demo;
  const header = await page.locator('header').innerText();
  await page.getByRole('link', { name: 'Swagger UI' }).click();
  await page.waitForURL('**/swagger.html');
  await started(page);
  expect(await page.locator('header').innerText()).toBe(header);
  const execute = async (id, status) => {
    const operation = page.locator(id);
    await operation.locator('.opblock-summary-control').click();
    // Swagger UI ignores Execute until it has drawn the fields.
    await operation.locator('.parameters input').first().waitFor();
    if (id.includes('Reference')) await operation.locator('input[placeholder="referenceId"]').fill('sepa-in-20261121-0042');
    await operation.getByRole('button', { name: 'Execute' }).click();
    await expect(operation.locator('.live-responses-table .response-col_status').last()).toContainText(status);
    return operation.locator('.live-responses-table .highlight-code').first();
  };
  const posted = await execute('#operations-Postings-recordPosting', '201');
  await expect(posted).toContainText('"referenceId": "sepa-in-20261121-0042"');
  await expect.poll(demo.lag).toBe(0);
  const found = await execute('#operations-Transactions-searchTransactionsByReference', '200');
  await expect(found).toContainText('"type": "TOP_UP"');

  // Both pages work on the same data.
  await page.getByRole('link', { name: 'Demo UI' }).click();
  await page.waitForURL((url) => !url.pathname.endsWith('swagger.html'));
  await started(page);
  expect((await demo.api('/query/transactions?referenceId=sepa-in-20261121-0042')).body.items).toHaveLength(1);
});
