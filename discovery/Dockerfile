FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
RUN mvn -B -ntp package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/discovery.jar app.jar
ENV BIND_ADDRESS=0.0.0.0
USER 10001
EXPOSE 8761
ENTRYPOINT ["java","-jar","/app/app.jar"]
