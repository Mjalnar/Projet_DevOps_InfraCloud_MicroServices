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

## Intégration continue (GitHub Actions)

Chaque service a son workflow. L'image n'est construite que si les tests **et** la qualité passent ;
sur `main` seulement, elle est publiée dans GHCR puis passe par la chaîne de preuves :

```
tests ────┐                                   ┌─ sign   : SBOM SPDX -> Cosign -> attestations provenance + SBOM
          ├──> image Docker ──(main, digest)──┤
qualité ──┘    (build sur PR, push GHCR       └─ verify : cosign verify -> gh attestation verify -> Trivy
                sur main uniquement)
```

| Workflow | Contrôles (checks) | Outils |
|---|---|---|
| [product-service.yml](.github/workflows/product-service.yml) | `Java tests`, `Java quality`, `Java Docker image` | JUnit 5 / MockMvc, Checkstyle |
| [order-service.yml](.github/workflows/order-service.yml) | `Java tests`, `Java quality`, `Java Docker image` | JUnit 5 / MockMvc / MockRestServiceServer, Checkstyle |
| [notification-service.yml](.github/workflows/notification-service.yml) | `Node tests`, `Node quality`, `Node Docker image` | node:test, ESLint, Prettier, npm audit |
| [secrets.yml](.github/workflows/secrets.yml) | `Secret detection` | Gitleaks (historique complet, binaire vérifié par SHA-256) |
| [dependency-review.yml](.github/workflows/dependency-review.yml) | `Dependency review` (PR uniquement) | dependency-review-action, seuil `high` |
| [supply-chain-policy.yml](.github/workflows/supply-chain-policy.yml) | `Supply-chain policy` | `scripts/course.py supply-chain-policy` |
| [_supply-chain.yml](.github/workflows/_supply-chain.yml) | `Sign and attest`, `Verify and scan` (main uniquement) | Syft, Cosign, actions/attest, gh, Trivy |

Les services Java partagent [_java-service.yml](.github/workflows/_java-service.yml) et [config/checkstyle/checkstyle.xml](config/checkstyle/checkstyle.xml).

- Permissions minimales : `contents: read` par défaut, élevées job par job (`packages`, `id-token`, `attestations`) seulement là où c'est nécessaire.
- Timeout sur chaque job, cache Maven / npm / Docker (gha), `concurrency` qui annule une exécution de PR obsolète.
- Pas de filtre `paths` sur `pull_request` : un contrôle **requis** qui ne se déclenche pas reste « en attente » et bloque la fusion.
- Rapports (JUnit, Checkstyle, ESLint, Gitleaks, SBOM, Trivy) téléversés en artefacts, rétention 7 jours.

### Chaîne logicielle (supply chain)

- **Références immuables** : chaque `uses:` est épinglé par SHA complet (version en commentaire), chaque `FROM` par digest `sha256`. [Dependabot](.github/dependabot.yml) propose les mises à jour par pull request.
- **Image** : publiée sur `ghcr.io/<owner>/<service>` ; toute la suite utilise `image@digest` issu de la sortie Buildx, jamais un tag.
- **SBOM** : SPDX JSON par image (Syft), en artefact `<service>-sbom` et en attestation.
- **Signature** : Cosign *keyless* (identité OIDC du workflow `_supply-chain.yml` sur `refs/heads/main`), aucune clé ni secret.
- **Vérification** avant scan :

```bash
cosign verify   --certificate-identity "https://github.com/<owner>/<repo>/.github/workflows/_supply-chain.yml@refs/heads/main"   --certificate-oidc-issuer https://token.actions.githubusercontent.com   ghcr.io/<owner>/product-service@sha256:<digest>
gh attestation verify oci://ghcr.io/<owner>/product-service@sha256:<digest> --repo <owner>/<repo>
```

### Reproduire la CI en local

```powershell
python scripts/course.py verify       # politique supply chain + tests + qualité (s'arrête au premier échec, code 1)
python scripts/course.py supply-chain-policy
python scripts/course.py prerequisites
python scripts/course.py test         # ou test-java / test-node
python scripts/course.py lint         # ou lint-java / lint-node
python scripts/course.py compose-up
python scripts/course.py smoke        # scénario de bout en bout sur la stack démarrée
python scripts/course.py compose-down
```

Sans Java 21 en local, les commandes Java s'exécutent automatiquement dans un conteneur Maven : seul Docker est requis.

## Images publiées (GHCR)

Les images signées sont publiées par la CI sur `ghcr.io/<owner>/<service>` (paquets liés au dépôt).
Pour les utiliser dans Kubernetes, décommenter la section `images:` de [k8s/kustomization.yaml](k8s/kustomization.yaml)
et y reporter le **digest** vérifié plutôt qu'un tag.

## Kubernetes (minikube)

```powershell
minikube start
# Rendre les images locales disponibles dans minikube (si non tirées depuis GHCR)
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
- [x] CI GitHub Actions : tests, qualité, image, détection de secrets (TP 01)
- [x] Chaîne logicielle : références épinglées, Dependabot, SBOM, Cosign, attestations, Trivy (TP 02)
- [ ] Gateway (Ingress ou Istio)
- [ ] Service mesh Istio + mTLS
- [ ] RBAC Kubernetes, sécurité des images
- [ ] Front-end
- [ ] gRPC (bonus)
- [ ] Déploiement cloud (bonus)
