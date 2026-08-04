# Cómo carga Spring Boot las conexiones a PostgreSQL, MongoDB y Redis desde `application.yml`

Explicación aplicada a **este proyecto** (`erp-lite`), multi-módulo Gradle, con los tres almacenes ya declarados como dependencias en `erp-infrastructure/build.gradle` pero con `erp-api/src/main/resources/application.yaml` todavía casi vacío:

```yaml
spring:
  application:
    name: erp-lite
```

---

## 1. De dónde sale el `Environment` (y por qué el `.yml` vive en `erp-api`)

`SpringApplication.run(ErpLiteApplication.class, args)` (en `erp-api`) hace, entre otras cosas:

1. Crea un `ConfigurableEnvironment` y le añade **`PropertySource`s en un orden de precedencia fijo** (de mayor a menor prioridad): argumentos `--foo=bar` de línea de comandos → variables de entorno del SO/contenedor → `application-{profile}.yml` activo → `application.yml`/`application.yaml` del classpath → valores por defecto de cada auto-configuración.
2. Ese `application.yaml` solo existe físicamente en `erp-api/src/main/resources/` porque es el **único módulo que empaqueta un jar ejecutable** (`org.springframework.boot` plugin aplicado, ver `erp-api/build.gradle`). `erp-domain`, `erp-application` y `erp-infrastructure` son jars de librería normales — no tiene sentido que tengan su propio `application.yml`, porque nunca se arrancan solos.
3. Aunque `spring-boot-starter-data-jpa`, `-data-mongodb`, `-data-redis` y `-cache` están declarados en `erp-infrastructure/build.gradle` (no en `erp-api`), **eso no importa a la hora de arrancar**: `erp-api` depende de `erp-infrastructure` (`implementation project(':erp-infrastructure')`), así que en tiempo de ejecución todo cuelga de **un único classpath** dentro del jar/proceso de `erp-api`. Gradle solo controla *quién declara* la dependencia en tiempo de compilación; Spring Boot, en tiempo de arranque, ve un classpath plano y no sabe (ni le importa) de qué módulo Gradle vino cada clase.

---

## 2. Cómo decide Spring Boot **qué** auto-configurar: todo depende del classpath

`@SpringBootApplication` en `ErpLiteApplication` combina `@ComponentScan` + `@EnableAutoConfiguration`. Este segundo es la pieza clave:

- Spring Boot lee un fichero interno (`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, dentro del propio jar de `spring-boot-autoconfigure`) con la lista completa de **candidatas** a auto-configuración: `DataSourceAutoConfiguration`, `HibernateJpaAutoConfiguration`, `MongoAutoConfiguration`, `MongoDataAutoConfiguration`, `RedisAutoConfiguration`, `RedisReactiveAutoConfiguration`, `CacheAutoConfiguration`, etc. — cientos de clases, para todo lo que Spring Boot sabe auto-configurar exista o no en el classpath.
- Cada una de esas clases está protegida con anotaciones condicionales que se evalúan **una a una** contra el classpath real y los beans ya registrados:
  - `@ConditionalOnClass(DataSource.class)` → solo se activa si la clase `javax.sql.DataSource` está en el classpath (la trae `spring-boot-starter-data-jpa` transitivamente vía `starter-jdbc`).
  - `@ConditionalOnClass(MongoClient.class)` → solo si el driver de Mongo está presente (lo trae `spring-boot-starter-data-mongodb`).
  - `@ConditionalOnClass(RedisConnectionFactory.class)` → solo si está `spring-boot-starter-data-redis` (que a su vez trae Lettuce como cliente por defecto).
  - `@ConditionalOnMissingBean(...)` → si tú ya defines manualmente un bean `DataSource`/`MongoClient`/`RedisConnectionFactory`, la auto-configuración de Spring Boot se retira y no pisa el tuyo.

En este proyecto, como los tres starters (`jpa`, `mongodb`, `redis`) están en el classpath **a la vez**, las tres cadenas de auto-configuración se activan simultáneamente — no hay que "elegir" una en la configuración; Spring Boot configura los tres almacenes en paralelo si detecta las tres dependencias.

---

## 3. Cómo el `.yml` llega a ser configuración tipada: `@ConfigurationProperties`

El YAML no se lee "a mano": cada tecnología tiene una clase `@ConfigurationProperties(prefix = "...")` que Spring Boot **enlaza automáticamente** (relaxed binding: `spring.data.mongodb.authentication-database` en YAML puede llegar como `authenticationDatabase` en el campo Java, indistintamente kebab-case/camelCase/env var `SPRING_DATA_MONGODB_AUTHENTICATION_DATABASE`).

| Almacén | Prefijo YAML | Clase de propiedades (Spring Boot) |
|---|---|---|
| SQL (PostgreSQL) | `spring.datasource.*` | `DataSourceProperties` |
| SQL / JPA | `spring.jpa.*` | `JpaProperties` |
| MongoDB | `spring.data.mongodb.*` | `MongoProperties` |
| Redis | `spring.data.redis.*` | `RedisProperties` |
| Cache abstraction | `spring.cache.*` | `CacheProperties` |

Estas clases de propiedades son las que reciben los valores del `.yml` y son, a su vez, las que consumen las auto-configuraciones para construir los beans reales de conexión.

---

## 4. Cadena SQL (PostgreSQL vía JPA/Hibernate)

Orden real de construcción de beans, en cuanto el contexto arranca:

1. **`DataSourceAutoConfiguration`** lee `DataSourceProperties` (`spring.datasource.url/username/password/driver-class-name`) y crea un `DataSource`. Como `HikariCP` está en el classpath (dependencia transitiva de `starter-jdbc`, que a su vez trae `starter-data-jpa`), el bean concreto es un **`HikariDataSource`** — es el pool por defecto de Spring Boot desde hace varias versiones, no hay que declararlo.
2. **A diferencia de Mongo/Redis, el pool de Hikari abre conexiones reales de forma ansiosa (*eager*)** al iniciarse: intenta abrir su `minimum-idle` de conexiones contra Postgres **durante el arranque del contexto**. Si Postgres no está accesible (contenedor `erp-postgres` caído, credenciales mal puestas), **el arranque de la aplicación falla rápido** (`Failed to configure a DataSource` / timeout de Hikari), no falla en silencio.
3. **`HibernateJpaAutoConfiguration`** (vía `JpaBaseConfiguration`) toma ese `DataSource` y construye el `EntityManagerFactory`: escanea el classpath en busca de `@Entity` a partir del paquete base de `@SpringBootApplication` (`com.debuggeandoideas.erp_lite`) — por eso `OrderEntity`/`ProductEntity`, aunque viven en el módulo `erp-infrastructure` en el paquete `...erp_lite.entities`, se detectan sin configuración adicional: cuelgan del mismo paquete raíz.
4. Encima se registra el `PlatformTransactionManager` (`JpaTransactionManager`), habilitando `@Transactional`.
5. **Estado actual de este proyecto**: como `application.yaml` no define `spring.datasource.*`, y el driver H2 embebido solo está en `testRuntimeOnly` (no en el classpath de ejecución normal, solo en tests), **arrancar `erp-api` fuera de los tests fallaría** al no poder construir el `DataSource` — hace falta rellenar `spring.datasource.url/username/password` para que apunte al Postgres de `docker-compose.yml`.

---

## 5. Cadena MongoDB

1. **`MongoAutoConfiguration`** lee `MongoProperties` (`spring.data.mongodb.uri`, o la forma "partida" `host`/`port`/`username`/`password`/`database`/`authentication-database`) y construye un `MongoClient` (driver reactivo o síncrono, según qué starter — aquí `spring-boot-starter-data-mongodb` = síncrono) a partir de un `MongoClientSettings`.
2. **Diferencia clave con Hikari: el driver de Mongo no bloquea el arranque del contexto esperando una conexión válida.** Al crear el `MongoClient` sí arrancan en segundo plano los hilos de *cluster monitoring* (SDAM: intenta descubrir el topology de los servidores semilla), pero eso ocurre de forma asíncrona — si Mongo está caído o las credenciales son incorrectas, **la aplicación arranca igualmente** y el error solo aparece en el primer uso real (`MongoTemplate.find(...)`, un `MongoRepository.save(...)`, o el health indicator de Actuator si estuviera activo).
3. **`MongoDataAutoConfiguration`** construye encima el `MongoDatabaseFactory` y el `MongoTemplate`, y activa el escaneo de repositorios (`MongoRepositoriesAutoConfiguration`) para interfaces que extiendan `MongoRepository`/`ReactiveMongoRepository`.
4. El `@Document(collection = "...")` en las clases (`CatalogDocument`, `ProductDocument`, `AuditLogDocument`, en `com.debuggeandoideas.erp_lite.documents`) no interviene en la conexión: solo lo usa el `MappingMongoConverter` para saber a qué colección serializar/deserializar, sobre la base de datos que ya resolvió `MongoProperties`.
5. **Punto de atención con este `docker-compose.yml`**: Mongo arranca con `MONGO_INITDB_ROOT_USERNAME`/`PASSWORD`, es decir, **requiere autenticación contra la base `admin`**. Si el `.yml` de Spring solo pone `database: erp_catalog_db` sin `authentication-database: admin`, la autenticación fallará (el usuario root solo existe en `admin`, no en `erp_catalog_db`).

---

## 6. Cadena Redis

1. **`RedisAutoConfiguration`** lee `RedisProperties` (`spring.data.redis.host/port/password/database`) y construye una `RedisConnectionFactory`. Con `spring-boot-starter-data-redis`, el cliente por defecto es **Lettuce** (no Jedis, que habría que añadirlo aparte).
2. Igual que Mongo, **Lettuce es no bloqueante por defecto**: la conexión "compartida" se crea de forma perezosa/reactiva y no impide que el contexto termine de arrancar si Redis no responde todavía — el fallo (`NOAUTH Authentication required` si falta password, o `Connection refused` si el contenedor no está) aparece en el primer comando real.
3. **`CacheAutoConfiguration`**, al detectar `RedisConnectionFactory` en el contexto y (opcionalmente) `spring.cache.type=redis`, registra un `RedisCacheManager` — es lo que permite usar `@Cacheable`/`@CacheEvict` una vez se añada `@EnableCaching` en algún `@Configuration`.
4. **Punto de atención**: el contenedor `erp-redis` arranca con `--requirepass secret`. Sin `spring.data.redis.password=secret` en el `.yml`, cualquier operación de caché fallará con `NOAUTH`.

---

## 7. Resumen del orden de arranque (timeline único, para los tres a la vez)

```
main() → SpringApplication.run()
   │
   ├─ 1. Environment: se parsea application.yaml + env vars + args (PropertySources)
   ├─ 2. ApplicationContext creado y "refresh()"
   ├─ 3. @EnableAutoConfiguration evalúa condiciones (@ConditionalOnClass/@ConditionalOnMissingBean)
   │        → coinciden simultáneamente: JPA + Mongo + Redis + Cache (los 3 starters están en el classpath)
   ├─ 4. Se bindan las @ConfigurationProperties: DataSourceProperties, JpaProperties,
   │        MongoProperties, RedisProperties, CacheProperties
   ├─ 5. Beans de conexión, en orden de dependencia:
   │        SQL   → HikariDataSource (conecta YA, fail-fast) → EntityManagerFactory → JpaTransactionManager
   │        Mongo → MongoClient (conecta en background, no bloquea) → MongoDatabaseFactory → MongoTemplate
   │        Redis → LettuceConnectionFactory (perezoso) → RedisTemplate / RedisCacheManager
   ├─ 6. Cada módulo Spring Data escanea SOLO las interfaces de su propio tipo:
   │        JpaRepository ↔ Spring Data JPA, MongoRepository ↔ Spring Data MongoDB,
   │        (Redis normalmente se usa vía RedisTemplate/@Cacheable, no repositorios)
   │        — así conviven los 3 sin ambigüedad aunque compartan el mismo @ComponentScan
   ├─ 7. CommandLineRunner/ApplicationRunner (si los hay) se ejecutan
   └─ 8. Aplicación "up" — Postgres YA está probado; Mongo/Redis se probarán en la primera query real
```

**Consecuencia práctica de esa asimetría**: si Postgres está mal configurado, la app **no levanta**. Si Mongo o Redis están mal configurados, la app **levanta igual** y el error aparece más tarde, al primer acceso — conviene apoyarse en Actuator (`management.health.mongo.enabled` / `management.health.redis.enabled`) si se quiere detectarlo también en el arranque.

---

## 8. Cómo quedaría el `.yml` para conectar con el `docker-compose.yml` de este repo

A título ilustrativo (no aplicado a `application.yaml` — decidme si queréis que lo añada), la configuración que encajaría con los tres servicios ya definidos en `docker-compose.yml`:

```yaml
spring:
  application:
    name: erp-lite

  datasource:
    url: jdbc:postgresql://localhost:5432/erp_db
    username: debuggeandoideas
    password: secret
  jpa:
    hibernate:
      ddl-auto: none

  data:
    mongodb:
      host: localhost
      port: 27017
      database: erp_catalog_db
      username: debuggeandoideas
      password: secret
      authentication-database: admin

    redis:
      host: localhost
      port: 6379
      password: secret

  cache:
    type: redis
```

## Pendiente / fuera de alcance de este documento

- No se ha modificado `erp-api/src/main/resources/application.yaml` — este documento es solo explicativo.
- No se cubre el perfil de test (`ErpLiteApplicationTests` usa H2 en memoria vía configuración inline, no este `.yml`).
- No se cubre Spring Boot Actuator ni los health indicators de Mongo/Redis/Datasource, mencionados solo como recomendación al final del punto 7.
