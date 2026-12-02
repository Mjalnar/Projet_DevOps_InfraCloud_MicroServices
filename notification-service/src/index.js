const express = require('express');
const amqp = require('amqplib');

const PORT = process.env.PORT || 8083;
const RABBITMQ_URL = process.env.RABBITMQ_URL || 'amqp://guest:guest@localhost:5672';
const EXCHANGE = 'shop.events';
const QUEUE = 'notification-service.orders';
const MAX_NOTIFICATIONS = 200;

// Stockage en mémoire (remplaçable plus tard par Redis / une BDD)
const notifications = [];
let brokerConnected = false;

const MESSAGES = {
  ORDER_CREATED: (e) => `Bonjour ${e.customerEmail}, votre commande #${e.orderId} (${e.quantity} x ${e.productName}) d'un montant de ${e.total} € a bien été enregistrée.`,
  ORDER_PAID: (e) => `Paiement reçu pour la commande #${e.orderId} (${e.total} €). Merci ${e.customerEmail} !`,
  ORDER_CANCELLED: (e) => `La commande #${e.orderId} a été annulée.`,
};

function handleEvent(event) {
  const format = MESSAGES[event.type];
  const notification = {
    id: notifications.length ? notifications[0].id + 1 : 1,
    type: event.type,
    orderId: event.orderId,
    to: event.customerEmail,
    message: format ? format(event) : `Événement inconnu : ${event.type}`,
    receivedAt: new Date().toISOString(),
  };
  notifications.unshift(notification);
  notifications.length = Math.min(notifications.length, MAX_NOTIFICATIONS);
  console.log(`[notification] -> ${notification.to} : ${notification.message}`);
}

async function connectBroker() {
  try {
    const connection = await amqp.connect(RABBITMQ_URL);
    const channel = await connection.createChannel();
    await channel.assertExchange(EXCHANGE, 'topic', { durable: true });
    await channel.assertQueue(QUEUE, { durable: true });
    await channel.bindQueue(QUEUE, EXCHANGE, 'order.*');
    await channel.prefetch(10);

    await channel.consume(QUEUE, (msg) => {
      if (!msg) return;
      try {
        handleEvent(JSON.parse(msg.content.toString()));
        channel.ack(msg);
      } catch (err) {
        console.error('[notification] message invalide, rejeté :', err.message);
        channel.nack(msg, false, false);
      }
    });

    brokerConnected = true;
    console.log(`[notification] connecté à RabbitMQ, écoute de ${EXCHANGE} (order.*)`);

    connection.on('close', () => {
      brokerConnected = false;
      console.warn('[notification] connexion RabbitMQ perdue, reconnexion dans 5 s');
      setTimeout(connectBroker, 5000);
    });
    connection.on('error', (err) => console.error('[notification] erreur RabbitMQ :', err.message));
  } catch (err) {
    brokerConnected = false;
    console.warn(`[notification] RabbitMQ indisponible (${err.message}), nouvel essai dans 5 s`);
    setTimeout(connectBroker, 5000);
  }
}

const app = express();

app.get('/api/notifications', (req, res) => {
  const { email } = req.query;
  res.json(email ? notifications.filter((n) => n.to === email) : notifications);
});

// Sondes pour Kubernetes
app.get('/health/live', (req, res) => res.json({ status: 'UP' }));
app.get('/health/ready', (req, res) =>
  brokerConnected ? res.json({ status: 'UP' }) : res.status(503).json({ status: 'DOWN', reason: 'broker' }));

app.listen(PORT, () => console.log(`[notification] HTTP sur le port ${PORT}`));
connectBroker();
