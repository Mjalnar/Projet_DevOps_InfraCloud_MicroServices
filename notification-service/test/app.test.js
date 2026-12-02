const { test, describe, before, after } = require('node:test');
const assert = require('node:assert/strict');
const { createApp, createStore, formatMessage } = require('../src/app');

const created = {
  type: 'ORDER_CREATED',
  orderId: 1,
  customerEmail: 'alice@example.com',
  productName: 'Clavier',
  quantity: 2,
  total: 179.8,
};

describe('formatMessage', () => {
  test('formate une commande créée', () => {
    assert.equal(
      formatMessage(created),
      "Bonjour alice@example.com, votre commande #1 (2 x Clavier) d'un montant de 179.8 € a bien été enregistrée.",
    );
  });

  test('formate un paiement', () => {
    assert.match(formatMessage({ ...created, type: 'ORDER_PAID' }), /Paiement reçu pour la commande #1/);
  });

  test('signale un événement inconnu', () => {
    assert.equal(formatMessage({ type: 'FOO' }), 'Événement inconnu : FOO');
  });
});

describe('createStore', () => {
  test('ajoute les notifications de la plus récente à la plus ancienne', () => {
    const store = createStore();
    store.add(created);
    store.add({ ...created, type: 'ORDER_PAID' });
    assert.deepEqual(
      store.list().map((n) => n.type),
      ['ORDER_PAID', 'ORDER_CREATED'],
    );
  });

  test('borne le nombre de notifications conservées', () => {
    const store = createStore(2);
    [1, 2, 3].forEach((orderId) => store.add({ ...created, orderId }));
    assert.deepEqual(
      store.list().map((n) => n.orderId),
      [3, 2],
    );
  });

  test('filtre par destinataire', () => {
    const store = createStore();
    store.add(created);
    store.add({ ...created, customerEmail: 'bob@example.com' });
    assert.equal(store.list('bob@example.com').length, 1);
  });
});

describe('API HTTP', () => {
  let server;
  let baseUrl;
  let connected = false;
  const store = createStore();

  before(async () => {
    store.add(created);
    server = createApp(store, () => connected).listen(0);
    await new Promise((resolve) => server.once('listening', resolve));
    baseUrl = `http://127.0.0.1:${server.address().port}`;
  });

  after(() => server.close());

  test('GET /api/notifications renvoie les notifications', async () => {
    const res = await fetch(`${baseUrl}/api/notifications`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body[0].to, 'alice@example.com');
  });

  test('la sonde readiness suit l’état du broker', async () => {
    assert.equal((await fetch(`${baseUrl}/health/ready`)).status, 503);
    connected = true;
    assert.equal((await fetch(`${baseUrl}/health/ready`)).status, 200);
  });

  test('la sonde liveness répond toujours', async () => {
    assert.equal((await fetch(`${baseUrl}/health/live`)).status, 200);
  });
});
