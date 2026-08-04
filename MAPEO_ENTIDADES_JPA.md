# Mapeo de entidades JPA / Hibernate — módulo `erp-infrastructure`

## Contexto técnico

- **Spring Boot**: `4.0.0` (gestiona la versión de Hibernate ORM vía BOM; en esta línea corresponde a Hibernate ORM 7.x).
- **Base de datos objetivo**: PostgreSQL (driver `org.postgresql:postgresql:42.7.8`).
- **Estrategia de esquema**: el esquema (`public`) ya existe y se gestiona fuera de la aplicación (no hay Flyway/Liquibase ni `application.yml` de producción en el repo). Las entidades se han mapeado para **encajar exactamente** con las tablas descritas en el CSV proporcionado, sin depender de generación automática de DDL (`ddl-auto`). En los tests (`ErpLiteApplicationTests`) se usa `ddl-auto=none` sobre H2 en modo `PostgreSQL`.
- **Paquete**: `com.debuggeandoideas.erp_lite.entities` (módulo `erp-infrastructure`).
- **Anotaciones Lombok**: `@Getter`/`@Setter` en vez de `@Data`, para evitar recursividad en `equals`/`hashCode`/`toString` a través de las relaciones bidireccionales.

## Tablas y claves

| Tabla | Entidad | PK | Generación |
|---|---|---|---|
| `orders` | `OrderEntity` | `id` (uuid) | `@UuidGenerator` (Hibernate, lado aplicación) |
| `order_products` | `OrderProductEntity` | `id` (uuid) | `@UuidGenerator` |
| `products` | `ProductEntity` | `id` (uuid) | `@UuidGenerator` |

**Decisión de diseño — generación de UUID**: el esquema define `DEFAULT uuid_generate_v4()` a nivel de base de datos (extensión `uuid-ossp`). Se optó por generar el UUID en la capa de aplicación con `org.hibernate.annotations.UuidGenerator` (`@Id @GeneratedValue @UuidGenerator`) en lugar de delegar en el default de Postgres. Motivo: permite conocer el `id` antes del `INSERT` (útil para logging, eventos de dominio, tests) y evita depender de que la extensión `uuid-ossp` esté siempre habilitada. Es funcionalmente equivalente de cara al esquema (mismo tipo `uuid`, mismo formato v4).

---

## `orders` → `OrderEntity`

```
@Entity
@Table(name = "orders", schema = "public",
       uniqueConstraints = @UniqueConstraint(name = "uk_orders_order_number", columnNames = "order_number"))
```

| Columna | Tipo BD | Null | Default BD | Campo Java | Mapeo |
|---|---|---|---|---|---|
| `id` | uuid, PK | NO | `uuid_generate_v4()` | `UUID id` | `@Id @GeneratedValue @UuidGenerator` |
| `order_number` | varchar(50), UNIQUE | NO | — | `String orderNumber` | `@Column(length = 50, nullable = false)` + unique constraint con nombre explícito |
| `customer_id` | bigint | NO | — | `Long customerId` | `@Column(nullable = false)` — **sin relación `@ManyToOne`**: el CSV no declara FK hacia ninguna tabla `customers` (`tabla_destino` vacío), así que se mapea como valor plano |
| `customer_name` | varchar(200) | NO | — | `String customerName` | `@Column(length = 200, nullable = false)` |
| `created_by` | varchar(100) | NO | — | `String createdBy` | `@Column(length = 100, nullable = false)` |
| `order_date` | timestamp | NO | `CURRENT_TIMESTAMP` | `LocalDateTime orderDate` | `@Column(nullable = false)`, con **default en Java `= LocalDateTime.now()`** |
| `status` | varchar(20) | NO | `'PENDING'` | `OrderStatus status` | `@Enumerated(EnumType.STRING)`, default Java `= OrderStatus.PENDING` |
| `total_amount` | numeric(15,2) | NO | — | `BigDecimal totalAmount` | `@Column(precision = 15, scale = 2, nullable = false)` |
| `currency` | varchar(3) | NO | `'USD'` | `String currency` | `@Column(length = 3, nullable = false)`, default Java `= "USD"` |
| `created_at` | timestamp | NO | `CURRENT_TIMESTAMP` | `LocalDateTime createdAt` | `@CreationTimestamp` (Hibernate gestiona el valor en el `INSERT`) |
| `updated_at` | timestamp | NO | `CURRENT_TIMESTAMP` | `LocalDateTime updatedAt` | `@UpdateTimestamp` (Hibernate gestiona el valor en `INSERT`/`UPDATE`) |
| — | — | — | — | `List<OrderProductEntity> items` | `@OneToMany(mappedBy = "order", cascade = ALL, orphanRemoval = true)` — lado inverso de la relación |

**Nota sobre `order_date` vs `created_at`**: el CSV define ambas columnas con `DEFAULT CURRENT_TIMESTAMP` y `NOT NULL`. Se mantienen como campos independientes porque tienen semántica distinta (`order_date` = fecha de negocio del pedido, `created_at` = auditoría técnica de la fila), pero solo `created_at`/`updated_at` usan `@CreationTimestamp`/`@UpdateTimestamp` (gestión automática de Hibernate). `order_date` recibe un valor por defecto a nivel de campo Java (`LocalDateTime.now()`) porque es un dato de negocio que la capa de aplicación puede sobrescribir explícitamente antes de persistir (por ejemplo, si se importa un pedido con fecha distinta a la de creación del registro).

**Corrección aplicada**: el campo `orderDate` no tenía valor por defecto en la versión previa del archivo. Como Hibernate incluye explícitamente el valor `NULL` en el `INSERT` cuando el campo Java es `null` (el `DEFAULT` de Postgres solo se activa si la columna se omite del `INSERT`, no si se envía `NULL`), esto habría provocado una violación de `NOT NULL` en cualquier alta que no fijara la fecha manualmente. Se alineó con el mismo patrón que ya usan `status`, `currency`, `stock` y `active`.

---

## `order_products` → `OrderProductEntity`

```
@Entity
@Table(name = "order_products", schema = "public")
```

| Columna | Tipo BD | Null | FK | Campo Java | Mapeo |
|---|---|---|---|---|---|
| `id` | uuid, PK | NO | — | `UUID id` | `@Id @GeneratedValue @UuidGenerator` |
| `order_id` | uuid | NO | `orders.id`, `fk_order_products_order`, `ON DELETE CASCADE` | `OrderEntity order` | `@ManyToOne(fetch = LAZY, optional = false)` + `@JoinColumn(nullable = false, foreignKey = @ForeignKey(name = "fk_order_products_order"))` |
| `product_id` | uuid | NO | `products.id`, `fk_order_products_product`, `ON DELETE RESTRICT` | `ProductEntity product` | `@ManyToOne(fetch = LAZY, optional = false)` + `@JoinColumn(nullable = false, foreignKey = @ForeignKey(name = "fk_order_products_product"))` |
| `product_name` | varchar(200) | NO | — | `String productName` | `@Column(length = 200, nullable = false)` |
| `quantity` | integer | NO | — | `Integer quantity` | `@Column(nullable = false)` |
| `unit_price` | numeric(15,2) | NO | — | `BigDecimal unitPrice` | `@Column(precision = 15, scale = 2, nullable = false)` |
| `subtotal` | numeric(15,2) | NO | — | `BigDecimal subtotal` | `@Column(precision = 15, scale = 2, nullable = false)` |

**Decisión de diseño — `product_name`/`unit_price`/`subtotal` desnormalizados**: aunque existe relación a `ProductEntity`, la tabla conserva copias de `product_name` y `unit_price` (y el `subtotal` calculado). Se respeta tal cual el esquema: son un snapshot histórico del producto en el momento de la venta, no deben sincronizarse automáticamente con `ProductEntity` si el precio del producto cambia después.

**Decisión de diseño — `ON DELETE`**: las acciones `CASCADE`/`RESTRICT` ya están definidas a nivel de base de datos (el esquema existe fuera de la aplicación, con `ddl-auto=none`), por lo que no se han replicado con `@OnDelete` de Hibernate — no generan DDL en este proyecto y añadirían una fuente de verdad duplicada. Si en el futuro Hibernate pasara a generar/validar el esquema, habría que añadir `@org.hibernate.annotations.OnDelete(action = OnDeleteAction.CASCADE)` en `order`.

---

## `products` → `ProductEntity`

```
@Entity
@Table(name = "products", schema = "public",
       uniqueConstraints = @UniqueConstraint(name = "uk_products_sku", columnNames = "sku"))
```

| Columna | Tipo BD | Null | Default BD | Campo Java | Mapeo |
|---|---|---|---|---|---|
| `id` | uuid, PK | NO | `uuid_generate_v4()` | `UUID id` | `@Id @GeneratedValue @UuidGenerator` |
| `sku` | varchar(50), UNIQUE | NO | — | `String sku` | `@Column(length = 50, nullable = false)` + unique constraint |
| `name` | varchar(200) | NO | — | `String name` | `@Column(length = 200, nullable = false)` |
| `description` | text | **sí** | — | `String description` | `@Column(columnDefinition = "text")` (sin `nullable = false`, ya que la columna admite `NULL`) |
| `price` | numeric(15,2) | NO | — | `BigDecimal price` | `@Column(precision = 15, scale = 2, nullable = false)` |
| `stock` | integer | NO | `0` | `Integer stock` | `@Column(nullable = false)`, default Java `= 0` |
| `category_id` | varchar(100) | **sí** | — | `String categoryId` | `@Column(length = 100)` — **sin relación**: el CSV no declara FK hacia una tabla `categories` |
| `image_url` | varchar(500) | **sí** | — | `String imageUrl` | `@Column(length = 500)` |
| `active` | boolean | NO | `true` | `Boolean active` | `@Column(nullable = false)`, default Java `= true` |
| `created_at` | timestamp | NO | `CURRENT_TIMESTAMP` | `LocalDateTime createdAt` | `@CreationTimestamp` |
| `updated_at` | timestamp | NO | `CURRENT_TIMESTAMP` | `LocalDateTime updatedAt` | `@UpdateTimestamp` |
| — | — | — | — | `List<OrderProductEntity> orderItems` | `@OneToMany(mappedBy = "product")` — sin `cascade`/`orphanRemoval`: borrar un producto no debe borrar sus líneas de pedido históricas (coherente con `ON DELETE RESTRICT` de `fk_order_products_product`) |

**Decisión de diseño — `category_id` como `String` plano**: pese al nombre, el esquema no define una FK real hacia ninguna tabla de categorías (`tabla_destino` vacío en el CSV), así que se mantiene como atributo simple y no como relación `@ManyToOne`.

---

## `OrderStatus` (enum)

Enum plano, sin anotaciones JPA propias (no se mapea como entidad independiente, solo se usa vía `@Enumerated(EnumType.STRING)` en `OrderEntity.status`):

```java
public enum OrderStatus { PENDING, PAID, CANCELLED, SHIPPED }
```

Se usa `EnumType.STRING` (no `ORDINAL`) para que el valor persistido coincida legible y establemente con `varchar(20)`, evitando que reordenar el enum en el futuro corrompa datos existentes.

---

## Relaciones — resumen

```
OrderEntity (1) ──< order_id  OrderProductEntity  product_id >── (1) ProductEntity
    "items"          (@ManyToOne LAZY, obligatorio)         "orderItems"
 (@OneToMany,                                            (@OneToMany,
  cascade=ALL,                                            sin cascade)
  orphanRemoval=true)
```

- `OrderEntity → OrderProductEntity`: cascada completa + `orphanRemoval`, porque las líneas de pedido no tienen sentido sin su pedido (coincide con `ON DELETE CASCADE` de `fk_order_products_order`).
- `ProductEntity → OrderProductEntity`: sin cascada, porque un producto puede eliminarse (lógicamente vía `active = false`, ya que hay `RESTRICT` a nivel de BD) sin afectar el historial de líneas de pedido ya facturadas.
- Ambas relaciones `@ManyToOne` en `OrderProductEntity` son `fetch = LAZY` y `optional = false`, reflejando las columnas `NOT NULL` del esquema.

## Pendiente / fuera de alcance de este mapeo

- No existe `application.yml`/`application.properties` de producción en el repo con la configuración del `DataSource` real (solo se configura inline en el test `ErpLiteApplicationTests` contra H2). Habrá que añadir la configuración de conexión a PostgreSQL (URL, usuario, credenciales — vía variables de entorno o `application.yml`) cuando se despliegue contra la base real.