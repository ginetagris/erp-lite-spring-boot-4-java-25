# Mapeo de documentos Spring Data MongoDB — módulo `erp-infrastructure`

## Contexto técnico

- **Spring Boot**: `4.0.0` con `spring-boot-starter-data-mongodb` (ya declarado en `erp-infrastructure/build.gradle`).
- **Base de datos objetivo**: MongoDB, base `erp_catalog_db` (ver `db/mongodb/init-mongo.js`).
- **Colecciones**: `catalogs`, `product_documents`, `audit_logs`.
- **Paquete**: `com.debuggeandoideas.erp_lite.documents` (módulo `erp-infrastructure`), paralelo al paquete `entities` usado para JPA/PostgreSQL.
- **Anotaciones Lombok**: `@Getter`/`@Setter`/`@NoArgsConstructor`/`@AllArgsConstructor`/`@Builder` en las clases `@Document` — mismo criterio que `ProductEntity`/`OrderEntity` (se evita `@Data` para no generar `equals`/`hashCode`/`toString` recursivos).
- **Objetos embebidos**: modelados como **`record`** (inmutables, sin necesidad de Lombok) en vez de clases, ya que no tienen identidad propia ni ciclo de vida independiente del documento contenedor — es la misma distinción domain-driven que ya existía implícitamente entre entidad (identidad) y value object (embebido).
- **Fechas**: `java.time.Instant` en vez de `LocalDateTime` (a diferencia del mapeo JPA). Motivo: los documentos Mongo guardan las fechas como `$date` en UTC (`Z`); `Instant` representa exactamente eso (un punto en el tiempo, sin zona horaria implícita), mientras que `LocalDateTime` perdería esa semántica y podría interpretarse con la zona horaria por defecto de la JVM al leer.
- **Dinero**: `BigDecimal` para cualquier valor monetario (`price`, y dentro de metadata: `fee`, `cost`), igual que en el mapeo JPA — nunca `double`/`float` para evitar errores de redondeo.

---

## `catalogs` → `CatalogDocument`

```java
@Document(collection = "catalogs")
```

| Campo JSON | Tipo Mongo | Campo Java | Tipo Java | Notas |
|---|---|---|---|---|
| `_id` | string | `id` | `String` | Id de negocio legible (`catalog-product-categories`), no UUID/ObjectId — se mapea como `String` con `@Id` |
| `active` | bool | `active` | `Boolean` | |
| `catalogType` | string | `catalogType` | `CatalogType` (enum) | Spring Data MongoDB serializa un enum por `name()` de forma nativa (sin `@Enumerated`, eso es cosa de JPA) — coincide tal cual con el string ya almacenado (`"PRODUCT_CATEGORIES"`, etc.) |
| `createdAt` | `$date` | `createdAt` | `Instant` | |
| `description` | string | `description` | `String` | |
| `items` | **array embebido** | `items` | `List<CatalogItem>` | **Corrección de diseño clave** — ver más abajo |
| `name` | string | `name` | `String` | |
| `updatedAt` | `$date` | `updatedAt` | `Instant` | |

### Corrección de diseño — `items` como array embebido, no `String`

El ejemplo de datos que diste trae `items` ya serializado como texto plano (`"[{id=cat-electronics, code=...}]"` — formato `toString()` de un `List<Map>` de Java, no JSON válido). Eso es un defecto de cómo se extrajo el ejemplo, no el formato real en Mongo: el script de carga real (`db/mongodb/init-mongo.js`) inserta `items` como un **array BSON de subdocumentos**, que es el modelado correcto en un documento Mongo (evita tener que parsear JSON manualmente cada vez que se lee un catálogo). El mapeo se hizo contra ese formato real: `List<CatalogItem>`, no `String`.

### `CatalogItem` (record embebido)

```java
public record CatalogItem(
        String id,
        String code,
        String value,
        String description,
        int displayOrder,
        CatalogItemMetadata metadata
) {}
```

### `CatalogItemMetadata` (record embebido)

`metadata` es polimórfico: su forma cambia según el `catalogType` del catálogo contenedor (no hay un único esquema fijo). Se modeló como **un solo record con todos los campos posibles, opcionales** — es el equivalente Java más directo a un subdocumento Mongo de forma variable, y permite tipar `fee`/`cost` como `BigDecimal` en vez de dejarlos como `Object`/`Double` en un `Map<String, Object>` genérico.

```java
public record CatalogItemMetadata(
        String icon,
        String color,
        BigDecimal fee,
        List<String> nextStatuses,
        BigDecimal cost,
        Integer estimatedDays,
        String flag,
        String currency,
        String phonePrefix,
        String symbol,
        Integer decimalPlaces
) {}
```

| `catalogType` | Campos de `metadata` realmente presentes |
|---|---|
| `PRODUCT_CATEGORIES` | `icon`, `color` |
| `ORDER_STATUSES` | `color`, `nextStatuses` |
| `PAYMENT_METHODS` | `icon`, **`fee`** (`BigDecimal`, ej. `2.9`) |
| `SHIPPING_METHODS` | `icon`, `cost` (`BigDecimal`), `estimatedDays` |
| `COUNTRIES` | `flag`, `currency`, `phonePrefix` |
| `CURRENCIES` | `symbol`, `decimalPlaces` |

Para cualquier catálogo dado, los campos que no aplican simplemente llegan como `null` — es el comportamiento estándar del `MappingMongoConverter` con un documento que solo trae un subconjunto de propiedades, no requiere configuración adicional.

### `CatalogType` (enum)

Se amplió más allá de los tres ejemplos del enunciado (`PRODUCT_CATEGORIES`, `ORDER_STATUSES`, `PAYMENT_METHODS`) para cubrir también `SHIPPING_METHODS`, `COUNTRIES` y `CURRENCIES`, que ya existen como datos semilla en `db/mongodb/init-mongo.js`:

```java
public enum CatalogType {
    PRODUCT_CATEGORIES,
    ORDER_STATUSES,
    PAYMENT_METHODS,
    SHIPPING_METHODS,
    COUNTRIES,
    CURRENCIES
}
```

---

## `product_documents` → `ProductDocument`

```java
@Document(collection = "product_documents")
```

| Campo JSON | Tipo Mongo | Campo Java | Tipo Java | Notas |
|---|---|---|---|---|
| `_id` | string (UUID literal) | `id` | `String` | El `_id` es un UUID **como string plano** (`"11111111-1111-1111-1111-111111111111"`), no un `Binary` BSON de subtipo UUID. Se mapea como `String` (no `java.util.UUID`) para no arrastrar la conversión automática a `Binary` que aplicaría Spring Data si el campo fuera `UUID`, lo que rompería la coincidencia con el dato ya insertado como string |
| `active` | bool | `active` | `Boolean` | |
| `categoryId` | string | `categoryId` | `String` | Sin relación: es la misma clave de negocio usada en `catalogs.items[].id`, pero Mongo no tiene FKs — se referencia por valor, no por `@DBRef` |
| `categoryName` | string | `categoryName` | `String` | Desnormalizado a propósito (evita un `$lookup`/join solo para mostrar el nombre) |
| `createdAt` | `$date` | `createdAt` | `Instant` | |
| `currency` | string | `currency` | `String` | |
| `description` | string | `description` | `String` | |
| `imageUrl` | string \| null | `imageUrl` | `String` | |
| `name` | string | `name` | `String` | |
| `price` | double | `price` | `BigDecimal` | |
| `sku` | string | `sku` | `String` | |
| `specifications` | **objeto embebido** | `specifications` | `ProductSpecifications` | |
| `stock` | int | `stock` | `Integer` | |
| `tags` | array de strings | `tags` | `List<String>` | |
| `updatedAt` | `$date` | `updatedAt` | `Instant` | |

### `ProductSpecifications` (record embebido)

```java
public record ProductSpecifications(
        String processor,
        String ram,
        String storage,
        String display,
        String weight
) {}
```

---

## `audit_logs` → `AuditLogDocument`

```java
@Document(collection = "audit_logs")
```

| Campo JSON | Tipo Mongo | Campo Java | Tipo Java | Notas |
|---|---|---|---|---|
| `_id` | `$oid` (ObjectId) | `id` | `org.bson.types.ObjectId` | A diferencia de `catalogs`/`product_documents` (ids de negocio como `String`), aquí el `_id` es un `ObjectId` Mongo nativo generado por el driver — se mapea con su tipo real en vez de forzarlo a `String`, evitando conversiones innecesarias |
| `className` | string | `className` | `String` | |
| `endpoint` | string | `endpoint` | `String` | |
| `errorMessage` | string \| null | `errorMessage` | `String` | |
| `executionTimeMs` | int/long | `executionTimeMs` | `Long` | |
| `ipAddress` | string | `ipAddress` | `String` | |
| `methodName` | string | `methodName` | `String` | |
| `success` | bool | `success` | `Boolean` | |
| `timestamp` | `$date` | `timestamp` | `Instant` | |
| `userId` | string | `userId` | `String` | |

Es un documento plano de auditoría, sin subdocumentos ni arrays — no requiere ningún `record` embebido.

---

## Resumen de archivos creados

```
erp-infrastructure/src/main/java/com/debuggeandoideas/erp_lite/documents/
├── CatalogType.java              (enum)
├── CatalogItemMetadata.java      (record — embebido)
├── CatalogItem.java              (record — embebido)
├── CatalogDocument.java          (class @Document — catalogs)
├── ProductSpecifications.java    (record — embebido)
├── ProductDocument.java          (class @Document — product_documents)
└── AuditLogDocument.java         (class @Document — audit_logs)
```

## Pendiente / fuera de alcance de este mapeo

- No se han creado los repositorios `MongoRepository<T, ID>` ni la configuración de conexión (`spring.data.mongodb.uri`) en `application.yml` — solo se pidió el mapeo de documentos.
- No se han replicado los índices de `db/mongodb/init-mongo.js` (`@Indexed`, `@TextIndexed`, `@CompoundIndex`) sobre las clases, ya que el script Mongo ya los crea explícitamente en la base y añadir anotaciones de índice a las clases sería una segunda fuente de verdad — si en el futuro se activa `spring.data.mongodb.auto-index-creation`, habría que decidir cuál de las dos gestiona los índices.
