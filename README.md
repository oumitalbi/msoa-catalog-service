# Catalog Service

Le service CATALOG expose en lecture seule le catalogue de produits de l'application e-commerce. Il utilise Spring Boot, Java 17, JdbcTemplate et la base SQLite fournie (`data/catalog.db`), sans rejouer le schéma ni les données d'initialisation.

Le service écoute sur le port `8082`.

## API

- `GET /products` : retourne tous les produits, triés par identifiant.
- `GET /products/{id}` : retourne un produit ou une erreur `404` s'il n'existe pas.

Chaque produit contient exactement les champs `id`, `name`, `category`, `price`, `image` et `description`.

Les erreurs sont au format JSON suivant :

```json
{"status": 404, "error": "Not Found", "message": "Product 999 not found"}
```

Un identifiant non numérique produit une erreur `400`. Les erreurs inattendues produisent une erreur `500` avec un message générique.

## Lancement

Depuis la racine `Catalog_Service` (le chemin SQLite est relatif à ce dossier) :

```shell
./mvnw spring-boot:run
```

Sous Windows, utiliser `mvnw.cmd spring-boot:run`.

## Tests

```shell
./mvnw test
```

Sous Windows, utiliser `mvnw.cmd test`.

## Exemples curl

```shell
curl http://localhost:8082/products
curl http://localhost:8082/products/1
curl http://localhost:8082/products/999
curl http://localhost:8082/products/abc
```

## Kafka

Chaque `GET /products/{id}` réussi publie de façon asynchrone un événement sur le topic `catalog-events`, avec l'identifiant du produit comme clé. Les erreurs de publication sont journalisées en WARN et ne modifient pas la réponse REST. Le broker n'est donc pas nécessaire pour lancer les tests ou consulter l'API.

Pour publier les événements, un broker Kafka doit être disponible sur `localhost:9092` et le topic `catalog-events` doit exister. La publication peut être désactivée avec `catalog.kafka.enabled=false`.

Format de l'événement :

```json
{"eventId":"<uuid>","type":"ProductViewed","source":"catalog","timestamp":"2026-11-25T18:30:00Z","data":{"productId":1}}
```

Pour observer les événements :

```shell
kafka-console-consumer --bootstrap-server localhost:9092 --topic catalog-events --from-beginning --property print.key=true --property key.separator=:
```

## Service Registry

Au démarrage, Catalog enregistre le service logique `products-service` auprès de l'API Gateway avec un `POST /registry/register`. L'enregistrement se fait dans un thread séparé ; une gateway indisponible ne bloque donc pas l'API. Après cinq tentatives espacées de trois secondes, l'enregistrement est abandonné et journalisé.

Les propriétés sont configurables dans `application.properties` et surchargeables par variables d'environnement :

| Propriété | Valeur par défaut | Variable d'environnement |
|---|---|---|
| `catalog.registry.enabled` | `true` | `CATALOG_REGISTRY_ENABLED` |
| `catalog.registry.gateway-url` | `http://127.0.0.1:8080` | `CATALOG_REGISTRY_GATEWAY_URL` |
| `catalog.registry.service-name` | `products-service` | `CATALOG_REGISTRY_SERVICE_NAME` |
| `catalog.registry.service-address` | `http://127.0.0.1:${server.port}` | `CATALOG_REGISTRY_SERVICE_ADDRESS` |

Par exemple, pour lancer Catalog sur le port `9192`, l'adresse enregistrée devient automatiquement `http://127.0.0.1:9192` :

```shell
./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=9192
```

Pour enregistrer une URL publique ngrok à la place, surchargez l'adresse :

```shell
CATALOG_REGISTRY_SERVICE_ADDRESS=https://example.ngrok-free.app ./mvnw spring-boot:run
```

Sous PowerShell :

```powershell
$env:CATALOG_REGISTRY_SERVICE_ADDRESS = "https://example.ngrok-free.app"
.\mvnw.cmd spring-boot:run
```

## Images des produits

Le champ `image` de chaque produit contient l'URL externe de son image. Le fichier `update-images.sql` met à jour ces URLs pour les six produits.

Si la base est reconstruite, exécuter les scripts depuis la racine du projet, dans cet ordre :

```shell
sqlite3 data/catalog.db < schema.sql
sqlite3 data/catalog.db < seed.sql
sqlite3 data/catalog.db < update-images.sql
```

Les images dépendent de sites externes ; une connexion Internet est requise pour les afficher.