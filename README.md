

# Patient Service

---

## Environment Variables

```
JAVA_TOOL_OPTIONS=-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005;
SPRING_DATASOURCE_PASSWORD=password;
SPRING_DATASOURCE_URL=jdbc:postgresql://patient-service-db:5432/db;
SPRING_DATASOURCE_USERNAME=admin_user;
SPRING_JPA_HIBERNATE_DDL_AUTO=update;
SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092;
SPRING_SQL_INIT_MODE=always
```

# Local First-Aid Assistant

The project includes an optional first-aid chat page for signed-in users. It accepts a text
description, up to four JPEG/PNG images, and one video up to 30 seconds. Video is reduced to at
most five frames locally; video audio is not analyzed. The default model is Ollama `gemma3:4b`,
which supports text and images. No external AI provider is called by this implementation.

### Assistant features

- **First-aid-only scope:** the model must label each request `first_aid` or `out_of_scope` in its
  structured response. The service replaces out-of-scope answers with a fixed refusal. This is an
  AI guard, not a guarantee; the model can still misclassify a request. The assistant is optional
  and does not replace the patient-management system's core functions.
- **New chat:** clears the in-memory conversation without requiring the user to sign out.
- **Upload preview and validation:** shows local image/video previews and checks file type, count,
  size, and video length before sending. The service repeats authoritative checks on the server.
- **Local model status:** after sign-in, checks whether Ollama responds and whether the configured
  model is downloaded; it displays the next setup step if either is missing.
- **Language selector:** requests answers in English, Hindi, Marathi, Spanish, or French.
- **Trusted resources:** links to [Indian Red Cross first-aid resources](https://www.indianredcross.org/ircs/program/firstaid/)
  and [American Red Cross first-aid steps](https://www.redcross.org/take-a-class/first-aid/performing-first-aid/first-aid-steps).

## Run it locally (macOS)

Use Java 21 and Maven. Install/update Ollama and install FFmpeg for video support:

```bash
brew install ffmpeg
brew install ollama   # only if Ollama is not already installed through its macOS app
brew upgrade ollama  # update an existing Homebrew installation
```

If Ollama was installed through the macOS app instead of Homebrew, update it from the official
[Ollama download page](https://ollama.com/download/mac). Quit an already-running old Ollama app
before replacing it.

The [Gemma 3 Ollama model](https://ollama.com/library/gemma3) requires Ollama 0.6 or later and
downloads roughly 3.4 GB for the 4B model. This project host previously reported Ollama 0.40.21,
so update Ollama and check `ollama --version` before continuing. If Ollama's
macOS app is already running, leave it running and skip `ollama serve`. Otherwise, in Terminal 1:

```bash
ollama serve
```

In Terminal 2, download the local vision model:

```bash
ollama pull gemma3:4b
```

In Terminal 3, start the existing auth service (the local H2 database is in-memory and resets
when this service stops):

```bash
cd auth-service
export JWT_SECRET="$(openssl rand -base64 32)"
export SPRING_DATASOURCE_URL='jdbc:h2:mem:authdb;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE'
export SPRING_DATASOURCE_USERNAME=sa
export SPRING_DATASOURCE_PASSWORD=
export SPRING_JPA_HIBERNATE_DDL_AUTO=update
export SPRING_JPA_DEFER_DATASOURCE_INITIALIZATION=true
export SPRING_SQL_INIT_MODE=always
mvn spring-boot:run
```

In Terminal 4, start the assistant:

```bash
cd first-aid-service
AUTH_SERVICE_URL=http://localhost:4005 OLLAMA_BASE_URL=http://localhost:11434 OLLAMA_MODEL=gemma3:4b mvn spring-boot:run
```

In Terminal 5, start the API gateway (the patient-service route is configured for the existing
local service on port 4000; the assistant itself only needs auth and Ollama):

```bash
cd api-gateway
AUTH_SERVICE_URL=http://localhost:4005 PATIENT_SERVICE_URL=http://localhost:4000 FIRST_AID_SERVICE_URL=http://localhost:4006 mvn spring-boot:run
```

Open [http://localhost:4004/first-aid/](http://localhost:4004/first-aid/) and sign in with the
repository's demo account `testuser@test.com` / `password123`. This is a demo credential only;
replace it and create individual accounts before letting other people use the system. Keep all
five terminal processes running while using the page. Use Ctrl+C in each terminal to stop them.

If you see `No plugin found for prefix 'protobuf'`, you ran a Maven command from the repository
root. The repository has no root Maven project. For the patient-service protobuf commands, first
run `cd patient-service`, then `mvn clean compile` or `mvn spring-boot:run`.

## Privacy and safety

- The assistant endpoint requires a valid project JWT. The service also checks the JWT with the
  auth service, even when reached without the gateway.
- Text, conversation history, images, and video are not written to a database or application
  logs. Video is held in a temporary directory and deleted after frame extraction. The browser
  keeps the short conversation only in memory; signing out or closing the tab clears it.
- Images are checked, resized, and re-encoded to remove embedded metadata. Limits are 4,000 text
  characters, four images (5 MB each), one video (20 MB and 30 seconds), and five extracted frames.
- This is general educational first-aid assistance, not a diagnostic or emergency service. The
  user should call their local emergency number for danger or rapidly worsening symptoms, and
  follow a dispatcher or trained medical professional. The built-in text red-flag screen is only
  a fallback; it cannot assess emergencies reliably, especially from images/video.
- Only trained/test users should try it with non-identifying examples until the feature has been
  clinically and security reviewed. Do not upload patient names, faces, records, or other
  identifying information.

## External model support (future work)

External providers are intentionally not implemented or called yet. `FIRST_AID_PROVIDER` defaults
to `ollama`; setting it to `external` currently returns a clear unavailable response. To add an
external API later, implement and review a provider adapter, document the provider and data
retention terms, send only the minimum necessary content over TLS, keep API keys on the server in
a secret manager/environment (never in the page or source control), and obtain the user's informed
consent before uploading text or media to that provider. No external API key is needed for the
current local Ollama setup.

# Billing Service

---

## gRPC Setup

Add the following to the `<dependencies>` section
```
<!--GRPC -->
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-netty-shaded</artifactId>
    <version>1.69.0</version>
</dependency>
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-protobuf</artifactId>
    <version>1.69.0</version>
</dependency>
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-stub</artifactId>
    <version>1.69.0</version>
</dependency>
<dependency> <!-- necessary for Java 9+ -->
    <groupId>org.apache.tomcat</groupId>
    <artifactId>annotations-api</artifactId>
    <version>6.0.53</version>
    <scope>provided</scope>
</dependency>
<dependency>
    <groupId>net.devh</groupId>
    <artifactId>grpc-spring-boot-starter</artifactId>
    <version>3.1.0.RELEASE</version>
</dependency>
<dependency>
    <groupId>com.google.protobuf</groupId>
    <artifactId>protobuf-java</artifactId>
    <version>4.29.1</version>
</dependency>

```

Replace the `<build>` section with the following

```

<build>
    <extensions>
        <!-- Ensure OS compatibility for protoc -->
        <extension>
            <groupId>kr.motd.maven</groupId>
            <artifactId>os-maven-plugin</artifactId>
            <version>1.7.0</version>
        </extension>
    </extensions>
    <plugins>
        <!-- Spring boot / maven  -->
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
        </plugin>

        <!-- PROTO -->
        <plugin>
            <groupId>org.xolstice.maven.plugins</groupId>
            <artifactId>protobuf-maven-plugin</artifactId>
            <version>0.6.1</version>
            <configuration>
                <protocArtifact>com.google.protobuf:protoc:3.25.5:exe:${os.detected.classifier}</protocArtifact>
                <pluginId>grpc-java</pluginId>
                <pluginArtifact>io.grpc:protoc-gen-grpc-java:1.68.1:exe:${os.detected.classifier}</pluginArtifact>
            </configuration>
            <executions>
                <execution>
                    <goals>
                        <goal>compile</goal>
                        <goal>compile-custom</goal>
                    </goals>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>

```

# Patient Service

---

## Environment Variables (complete list)
```bash
BILLING_SERVICE_ADDRESS=billing-service;
BILLING_SERVICE_GRPC_PORT=9005;
JAVA_TOOL_OPTIONS=-agentlib:jdwp\=transport\=dt_socket,server\=y,suspend\=n,address\=*:5005;
SPRING_DATASOURCE_PASSWORD=password;
SPRING_DATASOURCE_URL=jdbc:postgresql://patient-service-db:5432/db;
SPRING_DATASOURCE_USERNAME=admin_user;
SPRING_JPA_HIBERNATE_DDL_AUTO=update;
SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092;
SPRING_SQL_INIT_MODE=always
```


## gRPC Setup

Add the following to the `<dependencies>` section
```
<!--GRPC -->
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-netty-shaded</artifactId>
    <version>1.69.0</version>
</dependency>
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-protobuf</artifactId>
    <version>1.69.0</version>
</dependency>
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-stub</artifactId>
    <version>1.69.0</version>
</dependency>
<dependency> <!-- necessary for Java 9+ -->
    <groupId>org.apache.tomcat</groupId>
    <artifactId>annotations-api</artifactId>
    <version>6.0.53</version>
    <scope>provided</scope>
</dependency>
<dependency>
    <groupId>net.devh</groupId>
    <artifactId>grpc-spring-boot-starter</artifactId>
    <version>3.1.0.RELEASE</version>
</dependency>
<dependency>
    <groupId>com.google.protobuf</groupId>
    <artifactId>protobuf-java</artifactId>
    <version>4.29.1</version>
</dependency>

```

Replace the `<build>` section with the following

```

<build>
    <extensions>
        <!-- Ensure OS compatibility for protoc -->
        <extension>
            <groupId>kr.motd.maven</groupId>
            <artifactId>os-maven-plugin</artifactId>
            <version>1.7.0</version>
        </extension>
    </extensions>
    <plugins>
        <!-- Spring boot / maven  -->
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
        </plugin>

        <!-- PROTO -->
        <plugin>
            <groupId>org.xolstice.maven.plugins</groupId>
            <artifactId>protobuf-maven-plugin</artifactId>
            <version>0.6.1</version>
            <configuration>
                <protocArtifact>com.google.protobuf:protoc:3.25.5:exe:${os.detected.classifier}</protocArtifact>
                <pluginId>grpc-java</pluginId>
                <pluginArtifact>io.grpc:protoc-gen-grpc-java:1.68.1:exe:${os.detected.classifier}</pluginArtifact>
            </configuration>
            <executions>
                <execution>
                    <goals>
                        <goal>compile</goal>
                        <goal>compile-custom</goal>
                    </goals>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>

```

## Kafka Container

Copy/paste this line into the environment variables when running the container in intellij
```
KAFKA_CFG_ADVERTISED_LISTENERS=PLAINTEXT://kafka:9092,EXTERNAL://localhost:9094;KAFKA_CFG_CONTROLLER_LISTENER_NAMES=CONTROLLER;KAFKA_CFG_CONTROLLER_QUORUM_VOTERS=0@kafka:9093;KAFKA_CFG_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,EXTERNAL:PLAINTEXT,PLAINTEXT:PLAINTEXT;KAFKA_CFG_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093,EXTERNAL://:9094;KAFKA_CFG_NODE_ID=0;KAFKA_CFG_PROCESS_ROLES=controller,broker
```

## Kafka Producer Setup (Patient Service)

Add the following to `application.properties`
```
spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer
spring.kafka.consumer.value-deserializer=org.apache.kafka.common.serialization.ByteArrayDeserializer
```


# Notification Service

---

## Environment Vars

```
SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092
```

## Protobuf/Kafka 

Dependencies (add in addition to whats there)

```
<dependency>
    <groupId>org.springframework.kafka</groupId>
    <artifactId>spring-kafka</artifactId>
    <version>3.3.0</version>
</dependency>

<dependency>
    <groupId>com.google.protobuf</groupId>
    <artifactId>protobuf-java</artifactId>
    <version>4.29.1</version>
</dependency>
```

Update the build section in pom.xml with the following

```
    <build>
        <extensions>
            <!-- Ensure OS compatibility for protoc -->
            <extension>
                <groupId>kr.motd.maven</groupId>
                <artifactId>os-maven-plugin</artifactId>
                <version>1.7.0</version>
            </extension>
        </extensions>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>

            <plugin>
                <groupId>org.xolstice.maven.plugins</groupId>
                <artifactId>protobuf-maven-plugin</artifactId>
                <version>0.6.1</version>
                <configuration>
                    <protocArtifact>com.google.protobuf:protoc:3.25.5:exe:${os.detected.classifier}</protocArtifact>
                    <pluginId>grpc-java</pluginId>
                    <pluginArtifact>io.grpc:protoc-gen-grpc-java:1.68.1:exe:${os.detected.classifier}</pluginArtifact>
                </configuration>
                <executions>
                    <execution>
                        <goals>
                            <goal>compile</goal>
                            <goal>compile-custom</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
```


# Auth service

Dependencies (add in addition to whats there)

```
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-security</artifactId>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-test</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-api</artifactId>
            <version>0.12.6</version>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-impl</artifactId>
            <version>0.12.6</version>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-jackson</artifactId>
            <version>0.12.6</version>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>org.postgresql</groupId>
            <artifactId>postgresql</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>org.springdoc</groupId>
            <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
            <version>2.6.0</version>
        </dependency>
        <dependency>
          <groupId>com.h2database</groupId>
          <artifactId>h2</artifactId>
        </dependency>
       
```

## Environment Variables

```
SPRING_DATASOURCE_PASSWORD=password
SPRING_DATASOURCE_URL=jdbc:postgresql://auth-service-db:5432/db
SPRING_DATASOURCE_USERNAME=admin_user
SPRING_JPA_HIBERNATE_DDL_AUTO=update
SPRING_SQL_INIT_MODE=always
```


## Data.sql

```sql
-- Ensure the 'users' table exists
CREATE TABLE IF NOT EXISTS "users" (
    id UUID PRIMARY KEY,
    email VARCHAR(255) UNIQUE NOT NULL,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(50) NOT NULL
);

-- Insert the user if no existing user with the same id or email exists
INSERT INTO "users" (id, email, password, role)
SELECT '223e4567-e89b-12d3-a456-426614174006', 'testuser@test.com',
       '$2b$12$7hoRZfJrRKD2nIm2vHLs7OBETy.LWenXXMLKf99W8M4PUwO6KB7fu', 'ADMIN'
WHERE NOT EXISTS (
    SELECT 1
    FROM "users"
    WHERE id = '223e4567-e89b-12d3-a456-426614174006'
       OR email = 'testuser@test.com'
);



```


# Auth Service DB

## Environment Variables

```
POSTGRES_DB=db;POSTGRES_PASSWORD=password;POSTGRES_USER=admin_user
```
