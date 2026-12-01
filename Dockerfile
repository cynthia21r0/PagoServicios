FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY gradlew .
COPY gradle gradle
COPY build.gradle .
COPY settings.gradle .
COPY src src

RUN test -f src/main/resources/application.properties || cp src/main/resources/application.properties.example src/main/resources/application.properties
RUN chmod +x ./gradlew
RUN ./gradlew bootJar -x test && rm -f build/libs/*-plain.jar

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/build/libs/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
