const express = require('express');

const MESSAGES = {
  ORDER_CREATED: (e) =>
    `Bonjour ${e.customerEmail}, votre commande #${e.orderId} (${e.quantity} x ${e.productName}) ` +
    `d'un montant de ${e.total} € a bien été enregistrée.`,
  ORDER_PAID: (e) => `Paiement reçu pour la commande #${e.orderId} (${e.total} €). Merci ${e.customerEmail} !`,
  ORDER_CANCELLED: (e) => `La commande #${e.orderId} a été annulée.`,
};

function formatMessage(event) {
  const format = MESSAGES[event.type];
  return format ? format(event) : `Événement inconnu : ${event.type}`;
}

/** Stockage en mémoire des dernières notifications (remplaçable plus tard par Redis / une BDD). */
function createStore(max = 200) {
  const items = [];
  let nextId = 1;
  return {
    add(event) {
      const notification = {
        id: nextId++,
        type: event.type,
        orderId: event.orderId,
        to: event.customerEmail,
        message: formatMessage(event),
        receivedAt: new Date().toISOString(),
      };
      items.unshift(notification);
      items.length = Math.min(items.length, max);
      return notification;
    },
    list(email) {
      return email ? items.filter((n) => n.to === email) : [...items];
    },
  };
}

/** Application HTTP ; isBrokerConnected permet à la sonde readiness de refléter l'état de RabbitMQ. */
function createApp(store, isBrokerConnected) {
  const app = express();

  app.get('/api/notifications', (req, res) => res.json(store.list(req.query.email)));

  app.get('/health/live', (req, res) => res.json({ status: 'UP' }));
  app.get('/health/ready', (req, res) =>
    isBrokerConnected() ? res.json({ status: 'UP' }) : res.status(503).json({ status: 'DOWN', reason: 'broker' }),
  );

  return app;
}

module.exports = { createApp, createStore, formatMessage };
