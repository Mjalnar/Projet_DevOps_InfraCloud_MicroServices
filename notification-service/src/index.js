const amqp = require('amqplib');
const { createApp, createStore } = require('./app');

const PORT = process.env.PORT || 8083;
const RABBITMQ_URL = process.env.RABBITMQ_URL || 'amqp://guest:guest@localhost:5672';
const EXCHANGE = 'shop.events';
const QUEUE = 'notification-service.orders';

const store = createStore();
let brokerConnected = false;

async function connectBroker() {
  try {
    const connection = await amqp.connect(RABBITMQ_URL);
    const channel = await connection.createChannel();
    await channel.assertExchange(EXCHANGE, 'topic', { durable: true });
    await channel.assertQueue(QUEUE, { durable: true });
    await channel.bindQueue(QUEUE, EXCHANGE, 'order.*');
    await channel.prefetch(10);

    await channel.consume(QUEUE, (msg) => {
      if (!msg) {
        return;
      }
      try {
        const notification = store.add(JSON.parse(msg.content.toString()));
        console.log(`[notification] -> ${notification.to} : ${notification.message}`);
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

createApp(store, () => brokerConnected).listen(PORT, () => console.log(`[notification] HTTP sur le port ${PORT}`));
connectBroker();
