# Shop — projet DevOps microservices (EFREI S9)

Mini boutique en ligne découpée en microservices, conteneurisée avec Docker et déployable sur Kubernetes.

## Architecture

```
                 REST (synchrone)
  client ──► order-service ─────────────► product-service ──► PostgreSQL (db "products")
   │          (Spring Boot)                 (Spring Boot)
   │              │  └──────────────────────────────────────► PostgreSQL (db "orders")
   │              │ événements (asynchrone)
   │              ▼
   │          RabbitMQ  ── exchange topic "shop.events" ── routing keys order.*
   │              │
   │              ▼
   └─────► notification-service (Node.js / Express)
```

| Service | Techno | Port | Rôle |
|---|---|---|---|
| `product-service` | Java 21 / Spring Boot 3 / JPA | 8081 | Catalogue produits, gestion du stock |
| `order-service` | Java 21 / Spring Boot 3 / JPA / AMQP | 8082 | Commandes ; appelle product-service en REST, publie des événements |
| `notification-service` | Node.js 22 / Express / amqplib | 8083 | Consomme les événements et génère des notifications |
| `postgres` | PostgreSQL 16 | 5432 | Une base par service (*database per service*) |
| `rabbitmq` | RabbitMQ 3.13 | 5672 / 15672 | Message broker (console : guest / guest) |

### Événements (exchange `shop.events`, type topic)

| Routing key | Type | Émis quand |
|---|---|---|
| `order.created` | `ORDER_CREATED` | une commande est créée (stock réservé) |
| `order.paid` | `ORDER_PAID` | une commande est payée |
| `order.cancelled` | `ORDER_CANCELLED` | une commande est annulée (stock remis) |

## Lancer en local (Docker Compose)

Prérequis : Docker Desktop. Pas besoin de Java ni de Maven en local : la compilation se fait dans l'image Docker (build multi-étapes).

```powershell
docker compose up -d --build
```

### Tester

```powershell
# Catalogue
curl http://localhost:8081/api/products

# Créer une commande (réserve le stock via product-service + publie order.created)
curl -X POST http://localhost:8082/api/orders -H "Content-Type: application/json" -d '{\"customerEmail\":\"alice@example.com\",\"productId\":1,\"quantity\":2}'

# Payer / annuler
curl -X POST http://localhost:8082/api/orders/1/pay
curl -X POST http://localhost:8082/api/orders/1/cancel

# Notifications reçues via RabbitMQ
curl http://localhost:8083/api/notifications
```

### API

**product-service** — `GET/POST /api/products`, `GET/PUT/DELETE /api/products/{id}`, `POST /api/products/{id}/reserve`, `POST /api/products/{id}/release`
**order-service** — `GET/POST /api/orders`, `GET /api/orders/{id}`, `POST /api/orders/{id}/pay`, `POST /api/orders/{id}/cancel`
**notification-service** — `GET /api/notifications[?email=...]`, `GET /health/live`, `GET /health/ready`

Les services Spring exposent `/actuator/health` (+ `/liveness`, `/readiness` pour Kubernetes).

## Docker Hub

```powershell
docker login
docker tag product-service:0.0.1 <dockerhub-user>/product-service:0.0.1
docker push <dockerhub-user>/product-service:0.0.1
# idem pour order-service et notification-service
```

Puis décommenter la section `images:` de [k8s/kustomization.yaml](k8s/kustomization.yaml).

## Kubernetes (minikube)

```powershell
minikube start
# Rendre les images locales disponibles dans minikube (si non publiées sur Docker Hub)
minikube image load product-service:0.0.1
minikube image load order-service:0.0.1
minikube image load notification-service:0.0.1

kubectl apply -k k8s/
kubectl get pods -n shop
minikube service order-service -n shop --url
```

## Feuille de route (barème du sujet)

- [x] Microservices REST conteneurisés (Dockerfile multi-étapes, utilisateur non-root)
- [x] Deployments + Services Kubernetes, sondes liveness/readiness
- [x] Deux services qui communiquent en REST (order → product)
- [x] Troisième service piloté par événements (RabbitMQ)
- [x] Base de données (H2 in-memory en dev, PostgreSQL en Docker/K8s)
- [ ] Gateway (Ingress ou Istio)
- [ ] Service mesh Istio + mTLS
- [ ] RBAC Kubernetes, sécurité des images
- [ ] Front-end
- [ ] gRPC (bonus)
- [ ] Déploiement cloud (bonus)
