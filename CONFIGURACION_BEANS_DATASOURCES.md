# Configuración manual vía `@Bean` de PostgreSQL, MongoDB y Redis

Complementa a `CARGA_CONEXIONES_BASES_DATOS.md` (que explica lo que hace Spring Boot **automáticamente** a partir de `application.yml`). Aquí se sustituye esa auto-configuración por beans explícitos, declarados en `erp-infrastructure/src/main/java/com/debuggeandoideas/erp_lite/config/`:

```
config/
├── DataSourceConfig.java   (PostgreSQL / HikariCP)
├── MongoConfig.java        (MongoDB)
└── RedisConfig.java        (Redis)
```

Al declarar tú mismo el bean `DataSource` / `MongoClient` / `RedisConnectionFactory`, la auto-configuración equivalente de Spring Boot (`DataSourceAutoConfiguration`, `MongoAutoConfiguration`, `RedisAutoConfiguration`) se retira automáticamente vía `@ConditionalOnMissingBean` — no hay conflicto ni doble inicialización, la tuya gana. Todo lo que Spring Data construye **encima** de ese bean (`EntityManagerFactory`, `MongoTemplate`, `RedisCacheManager` vía Actuator, etc.) se sigue montando solo, usando la conexión que tú entregaste.

Los valores de conexión se leen con `@Value("${propiedad:valor-por-defecto}")`, con el mismo prefijo (`spring.datasource.*`, `spring.data.mongodb.*`, `spring.data.redis.*`) que usaría la auto-configuración — así el `.yml` sigue siendo el sitio para sobrescribir host/usuario/password por entorno, y los valores por defecto coinciden con los del `docker-compose.yml` del repo (Postgres `erp_db`, Mongo `erp_catalog_db`, Redis con `--requirepass secret`).

---

## 1. PostgreSQL — `DataSourceConfig`

```java
@Configuration
public class DataSourceConfig {

    @Bean
    public DataSource dataSource(
            @Value("${spring.datasource.url:jdbc:postgresql://localhost:5432/erp_db}") String url,
            @Value("${spring.datasource.username:debuggeandoideas}") String username,
            @Value("${spring.datasource.password:secret}") String password) {

        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setPoolName("erp-hikari-pool");
        dataSource.setMaximumPoolSize(10);
        dataSource.setMinimumIdle(2);
        dataSource.setConnectionTimeout(5_000);
        return dataSource;
    }
}
```

- Se construye un `HikariDataSource` explícito en vez de dejar que `DataSourceBuilder.create().build()` elija el pool — así se controlan a mano `maximumPoolSize`/`minimumIdle`/`connectionTimeout`, parámetros que normalmente irían bajo `spring.datasource.hikari.*` en el `.yml`.
- Este bean **sigue conectando de forma ansiosa** (fail-fast) igual que la versión auto-configurada: Hikari abre conexiones reales contra Postgres en cuanto el bean se instancia.
- `HibernateJpaAutoConfiguration` sigue actuando sin cambios: toma este `DataSource` y construye `EntityManagerFactory` + `JpaTransactionManager` como siempre.

## 2. MongoDB — `MongoConfig`

```java
@Configuration
public class MongoConfig {

    @Bean
    public MongoClient mongoClient(
            @Value("${spring.data.mongodb.host:localhost}") String host,
            @Value("${spring.data.mongodb.port:27017}") int port,
            @Value("${spring.data.mongodb.username:debuggeandoideas}") String username,
            @Value("${spring.data.mongodb.password:secret}") String password,
            @Value("${spring.data.mongodb.authentication-database:admin}") String authenticationDatabase) {

        String uri = "mongodb://%s:%s@%s:%d/?authSource=%s"
                .formatted(username, password, host, port, authenticationDatabase);

        MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(uri))
                .build();

        return MongoClients.create(settings);
    }

    @Bean
    public MongoDatabaseFactory mongoDatabaseFactory(
            MongoClient mongoClient,
            @Value("${spring.data.mongodb.database:erp_catalog_db}") String database) {
        return new SimpleMongoClientDatabaseFactory(mongoClient, database);
    }

    @Bean
    public MongoTemplate mongoTemplate(MongoDatabaseFactory mongoDatabaseFactory) {
        return new MongoTemplate(mongoDatabaseFactory);
    }
}
```

- Tres beans encadenados, en el mismo orden en que los construiría la auto-configuración: `MongoClient` → `MongoDatabaseFactory` → `MongoTemplate`.
- El `authSource=admin` en la cadena de conexión es explícito: el contenedor `erp-mongodb` crea el usuario root solo en la base `admin` (`MONGO_INITDB_ROOT_USERNAME/PASSWORD`), así que autenticar contra `erp_catalog_db` directamente fallaría.
- El `MongoClient` sigue sin bloquear el arranque del contexto: la conexión real (descubrimiento del cluster) ocurre en background igual que con la auto-configuración.

## 3. Redis — `RedisConfig`

```java
@Configuration
public class RedisConfig {

    @Bean
    public RedisConnectionFactory redisConnectionFactory(
            @Value("${spring.data.redis.host:localhost}") String host,
            @Value("${spring.data.redis.port:6379}") int port,
            @Value("${spring.data.redis.password:secret}") String password) {

        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(host, port);
        configuration.setPassword(password);
        return new LettuceConnectionFactory(configuration);
    }

    @Bean
    public RedisTemplate<String, String> redisTemplate(RedisConnectionFactory redisConnectionFactory) {
        RedisTemplate<String, String> redisTemplate = new RedisTemplate<>();
        redisTemplate.setConnectionFactory(redisConnectionFactory);
        redisTemplate.setKeySerializer(new StringRedisSerializer());
        redisTemplate.setValueSerializer(new StringRedisSerializer());
        redisTemplate.setHashKeySerializer(new StringRedisSerializer());
        redisTemplate.setHashValueSerializer(new StringRedisSerializer());
        return redisTemplate;
    }

    @Bean
    public CacheManager cacheManager(RedisConnectionFactory redisConnectionFactory) {
        RedisCacheConfiguration cacheConfiguration = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(10))
                .disableCachingNullValues();

        return RedisCacheManager.builder(redisConnectionFactory)
                .cacheDefaults(cacheConfiguration)
                .build();
    }
}
```

- `RedisConnectionFactory` manual con **Lettuce** (mismo cliente que traería la auto-configuración) y `RedisStandaloneConfiguration`, necesaria para poder fijar el `password` que exige `--requirepass secret` en `docker-compose.yml`.
- `RedisTemplate<String, String>` se declara explícitamente para forzar `StringRedisSerializer` en claves y valores — la razón habitual para escribir este bean a mano es evitar el serializador JDK por defecto de Spring Boot (binario, ilegible desde `redis-cli`/Redis Commander). Este proyecto no tiene `jackson-databind` en el classpath de `erp-infrastructure`, así que se mantiene `String` en vez de JSON; si se necesitara cachear objetos complejos habría que añadir esa dependencia y cambiar a `GenericJackson2JsonRedisSerializer`.
- `CacheManager` (`RedisCacheManager`) con TTL de 10 minutos y sin cachear valores `null` — es el bean que habilita `@Cacheable`/`@CacheEvict` una vez se añada `@EnableCaching` en alguna clase de configuración.

## Pendiente / fuera de alcance

- No se ha añadido `@EnableCaching` en ninguna clase — sin ella, el `CacheManager` existe como bean pero `@Cacheable` no se activa.
- No se ha tocado `application.yaml`; los valores por defecto de los `@Value` ya cubren el `docker-compose.yml` del repo, pero cualquier entorno distinto debe sobreescribir `spring.datasource.*` / `spring.data.mongodb.*` / `spring.data.redis.*`.
- Si el proyecto ha reorganizado mientras tanto los paquetes de entidades/documentos (por ejemplo bajo `persistence.jpa` / `persistence.mongo`), estos tres `@Configuration` no dependen de esa ubicación — solo construyen la conexión, no referencian ninguna clase `@Entity`/`@Document` en concreto.
