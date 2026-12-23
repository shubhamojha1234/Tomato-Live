ARG BUILD=source
FROM maven:3.9-eclipse-temurin-21-alpine AS source
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B -ntp -Dmaven.test.skip=true package && cp target/tomato-*.jar /app.jar

FROM scratch AS prebuilt
COPY target/tomato-*.jar /app.jar

FROM ${BUILD} AS artifact
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=artifact --chown=10001:10001 --chmod=0444 /app.jar tomato.jar
USER 10001:10001
EXPOSE 8090
ENTRYPOINT ["java","-XX:MaxRAMPercentage=65.0","-jar","tomato.jar"]
