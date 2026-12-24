# gateway-full-aot-jvm

The plugins built for the two ahead-of-time builds that stay on the JVM — port `8222`: **Spring
ahead-of-time processing**, which generates the bean definitions at build time, and a JDK **AOT
cache**, which records what a first run loaded and replays it on the next. The two stack. No
registry, Redis, Kafka or authorization server is needed.

## Run it

```console
mvn -DskipTests install                     # from the repository root, once
mvn -pl spring-cloud-gateway-samples/gateway/gateway-full-aot-jvm package
cd spring-cloud-gateway-samples/gateway/gateway-full-aot-jvm/target
```

### Spring ahead-of-time processing

```console
java -Dspring.aot.enabled=true -jar sample-gateway-full-aot-jvm-*.jar
```

`process-aot` is bound in this module's `pom.xml`, so `package` generates the sources; the
property is what makes the run use them. Without it the same jar starts the ordinary way. The
conditions are evaluated during the build — see
[AOT and native image](../../../README.md#aot-and-native-image).

### JDK AOT cache

A cache is written by a run that **ends by itself**, which a gateway otherwise never does.
`--sample.training-run=true` closes the context as soon as the gateway is up:

```console
java -XX:AOTCacheOutput=gateway.aot -jar sample-gateway-full-aot-jvm-*.jar \
     --server.port=0 --sample.training-run=true
java -XX:AOTCache=gateway.aot -jar sample-gateway-full-aot-jvm-*.jar
```

The one-step `-XX:AOTCacheOutput` needs **JDK 25** (JEP 514); JDK 24 has the cache only as the
two-step `-XX:AOTMode=record`, then `-XX:AOTMode=create`; an older JDK has AppCDS,
`-XX:ArchiveClassesAtExit=gateway.jsa`, then `-XX:SharedArchiveFile=gateway.jsa`.

Rebuild the cache whenever the application or its dependencies change: a stale cache is
ignored.

To stack the two, pass `-Dspring.aot.enabled=true` to both the training run and the run that
reads the cache.

### What each one saves

Measured on this sample, JDK 25, Apple silicon, the median of three starts:

| Start | Time to `Started` |
| --- | --- |
| Plain | 3.15 s |
| `-Dspring.aot.enabled=true` | 2.24 s |
| `-XX:AOTCache=gateway.aot` | 2.50 s |
| Both | 2.03 s |

## What to look at

| What | Url |
| --- | --- |
| The console | http://localhost:8222/ui |
| The routes the gateway built | http://localhost:8222/actuator/gateway/routes |
| Health | http://localhost:8222/actuator/health |
| The passive-scan readings | http://localhost:8222/passive-scan/routes |
| The scanner coverage | http://localhost:8222/passive-scan/coverage |

The actuator's gateway endpoints, the metrics, the audit tail and the findings sit behind the
sample's one user, `sample` / `sample`; the home page, the login page and the passive-scan
readings are open.

The generated metadata, from `target`, is the file a native image is built from:

```console
cat spring-aot/main/resources/META-INF/native-image/*/*/reachability-metadata.json
```

## Profiles

None. See [gateway-full-native](../gateway-full-native/README.md) for the native image.
