import { expect, test as base } from '@playwright/test';

const CUSTOMER = 'cus_10000000000000000000000000';

const started = async (page) => {
  await page.locator('#boot[hidden], #boot.failed').waitFor({ state: 'attached', timeout: 20_000 });
  expect(await page.locator('#boot.failed').allTextContents()).toEqual([]);
};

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

    const sql = (statement) => page.evaluate(async (s) => {
      const { idle, save, sql: run } = await import(new URL('runtime.js', location.href));
      await idle();
      const answer = run(s);
      save();
      return answer;
    }, statement);
    await use({
      page,
      sql,
      api: (url, init) => page.evaluate(async ([u, i]) => {
        const { apiFetch } = await import(new URL('runtime.js', location.href));
        const response = await apiFetch(u, i);
        return { status: response.status, body: await response.json() };
      }, [url, init]),
      lag: async () => Number(await sql('SELECT (SELECT count(*) FROM demo.event) - (SELECT sum(next_offset) FROM demo.consumer_offset)')),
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

const button = (page, name) => page.getByRole('button', { name, exact: true });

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

test('5. a redelivered event is not counted twice', async ({ demo }) => {
  const before = await demo.available();
  const { referenceId } = await post(demo.page, 'Top-up');
  await expect.poll(demo.lag).toBe(0);
  const projections = await demo.projections();

  await demo.sql('UPDATE demo.consumer_offset SET next_offset = next_offset - 1');
  await expect.poll(demo.lag).toBe(0);
  expect(await demo.projections()).toBe(projections);
  expect((await demo.api(`/query/transactions?referenceId=${referenceId}`)).body.items).toHaveLength(1);
  expect(await demo.available()).toBe(before + 5_730);
});

test('6. a replay from offset 0 rebuilds identical query tables', async ({ demo }) => {
  const before = await demo.projections();
  await demo.sql(`TRUNCATE query.transaction, query.account_transaction, query.transaction_entry, query.balance_version;
    UPDATE demo.consumer_offset SET next_offset = 0`);
  await expect.poll(demo.lag, { timeout: 15_000 }).toBe(0);
  expect(await demo.projections()).toBe(before);
});

test('7. debits equal credits per currency across all accounts', async ({ demo }) => {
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

  await page.getByRole('link', { name: 'Demo UI' }).click();
  await page.waitForURL((url) => !url.pathname.endsWith('swagger.html'));
  await started(page);
  expect((await demo.api('/query/transactions?referenceId=sepa-in-20261121-0042')).body.items).toHaveLength(1);
});
