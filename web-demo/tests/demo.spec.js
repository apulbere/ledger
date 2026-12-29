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

    await use({
      page,
      api: (url) => page.evaluate(async (u) => {
        const { apiFetch } = await import(new URL('runtime.js', location.href));
        return (await apiFetch(u)).json();
      }, url),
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

const byReference = (demo, referenceId) => async () => (await demo.api(`/query/transactions?referenceId=${referenceId}`)).items;

test('a posting is recorded, found by search and survives a reload', { tag: '@every-browser' }, async ({ demo }) => {
  const { page } = demo;
  const posted = await post(page, 'Top-up');
  await expect(page.locator('.account', { hasText: 'Customer, available' })).toContainText('Credit EUR 57.30');
  await expect(page.locator('#found tr').first()).toContainText(posted.referenceId);

  await page.waitForTimeout(500);
  await page.reload();
  await started(page);
  expect(await byReference(demo, posted.referenceId)()).toEqual([posted]);
  const { items } = await demo.api(`/query/totals?accountId=${CUSTOMER}`);
  expect(items.find((t) => t.type === 'TOP_UP' && t.currency === 'EUR')).toMatchObject({ postingCount: 2, credits: 35_730 });
});

test('rejected postings show the problem of the service', async ({ demo }) => {
  const { page } = demo;
  const rejected = async (status) => {
    await button(page, 'Post').click();
    await expect(page.locator('#status')).toHaveText(String(status));
    return JSON.parse(await page.locator('#response').textContent());
  };
  await post(page, 'Top-up');
  expect(await rejected(409)).toEqual({
    title: 'Conflict',
    status: 409,
    detail: 'A posting with this Idempotency-Key is already recorded',
    instance: '/transactions',
    code: 'IDEMPOTENCY_KEY_REUSED',
  });

  await button(page, 'Top-up').click();
  const body = page.locator('#body');
  await body.fill((await body.inputValue()).replace('5730', '5729'));
  expect(await rejected(422)).toEqual({
    title: 'Unprocessable Content',
    status: 422,
    detail: 'EUR debits 5730 do not equal credits 5729',
    instance: '/transactions',
    code: 'UNBALANCED',
    currency: 'EUR',
    debits: 5730,
    credits: 5729,
  });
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
  await expect.poll(byReference(demo, 'sepa-in-20261121-0042')).toHaveLength(1);
  const found = await execute('#operations-Transactions-searchTransactionsByReference', '200');
  await expect(found).toContainText('"type": "TOP_UP"');

  await page.getByRole('link', { name: 'Demo UI' }).click();
  await page.waitForURL((url) => !url.pathname.endsWith('swagger.html'));
  await started(page);
  expect(await byReference(demo, 'sepa-in-20261121-0042')()).toHaveLength(1);
});
