// Request bodies for the presets and the seed, in the shapes of the journal's OpenAPI examples.
export const customer = `cus_${'1'.padEnd(26, '0')}`;

const [available, held] = ['AVAILABLE', 'HELD'].map((bucket) =>
  (direction, amount, currency) => ({ accountId: customer, bucket, direction, amount, currency }));
const internal = (accountId, direction, amount, currency) => ({ accountId, direction, amount, currency });

/** Interchange of 0.2%, which upstream works out; none on very small amounts. */
function schemeEntries(direction, amount, currency) {
  const interchange = Math.floor(amount * 0.002);
  return [
    internal('int_SETTLEMENT_VISA', direction, amount - interchange, currency),
    ...(interchange > 0 ? [internal('int_INTERCHANGE_INCOME', direction, interchange, currency)] : []),
  ];
}

const posting = ({ referenceId, occurredAt }, type, description, entries, metadata) =>
  ({ type, referenceId, occurredAt, description, metadata, entries });

/** Each takes { amount, currency, referenceId, occurredAt, merchant }; amounts are in minor units. */
export const presets = {
  TOP_UP: ({ amount, currency, ...p }) => posting(p, 'TOP_UP', 'Top-up: bank transfer',
    [available('CREDIT', amount, currency), internal(`int_BANK_NOSTRO_${currency}`, 'DEBIT', amount, currency)]),
  CARD_AUTHORIZATION: ({ amount, currency, ...p }) => posting(p, 'CARD_AUTHORIZATION', `Card hold: ${p.merchant}`,
    [available('DEBIT', amount, currency), held('CREDIT', amount, currency)], { scheme: 'VISA', merchant: p.merchant }),
  CARD_CLEARING: ({ amount, currency, ...p }) => posting(p, 'CARD_CLEARING', `Clearing: ${p.merchant}`,
    [held('DEBIT', amount, currency), ...schemeEntries('CREDIT', amount, currency)], { scheme: 'VISA' }),
  // About 87% of the hold clears, in whole units; the rest goes back to the customer.
  PARTIAL_CLEARING: ({ amount, currency, ...p }) => {
    const cleared = Math.round((amount * 0.87) / 100) * 100;
    return posting(p, 'CARD_CLEARING', `Partial clearing: ${p.merchant}`, [held('DEBIT', amount, currency),
      ...schemeEntries('CREDIT', cleared, currency), available('CREDIT', amount - cleared, currency)], { scheme: 'VISA' });
  },
  CARD_REFUND: ({ amount, currency, ...p }) => posting(p, 'CARD_REFUND', `Refund: ${p.merchant}`,
    [available('CREDIT', amount, currency), ...schemeEntries('DEBIT', amount, currency)], { scheme: 'VISA' }),
  CARD_REVERSAL: ({ amount, currency, ...p }) => posting(p, 'CARD_REVERSAL', `Reversal: ${p.merchant}`,
    [held('DEBIT', amount, currency), available('CREDIT', amount, currency)]),
  FX_CONVERSION: ({ amount, currency, ...p }) => {
    // To USD, at a sample rate.
    const bought = Math.round(amount * 1.1);
    return posting(p, 'FX_CONVERSION', `Currency exchange: ${currency} to USD`, [
      available('DEBIT', amount, currency), internal(`int_FX_POSITION_${currency}`, 'CREDIT', amount, currency),
      internal('int_FX_POSITION_USD', 'DEBIT', bought, 'USD'), available('CREDIT', bought, 'USD')]);
  },
  SCHEME_SETTLEMENT: ({ amount, currency, ...p }) => posting(p, 'SCHEME_SETTLEMENT', 'Settlement: VISA',
    [internal('int_SETTLEMENT_VISA', 'DEBIT', amount, currency), internal(`int_BANK_NOSTRO_${currency}`, 'CREDIT', amount, currency)]),
};

/** One grocery payment from start to finish: topped up, held, cleared, settled. */
export function seed(now = Date.now()) {
  const at = (daysAgo, hour) => new Date(Math.floor(now / 86_400_000 - daysAgo) * 86_400_000 + hour * 3_600_000).toISOString();
  const payment = { currency: 'EUR', amount: 5_730, merchant: 'Corner Grocery', referenceId: 'card-7001' };
  return [
    presets.TOP_UP({ currency: 'EUR', amount: 30_000, referenceId: 'sepa-in-1001', occurredAt: at(4, 8) }),
    presets.CARD_AUTHORIZATION({ ...payment, occurredAt: at(3, 12) }),
    presets.CARD_CLEARING({ ...payment, occurredAt: at(2, 3) }),
    presets.SCHEME_SETTLEMENT({ currency: 'EUR', amount: 5_719, referenceId: 'visa-settlement-1', occurredAt: at(1, 5) }),
  ];
}
