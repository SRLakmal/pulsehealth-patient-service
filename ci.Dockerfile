FROM eclipse-temurin:17-jre
WORKDIR /app
COPY target/patient-service.jar app.jar
ENV BIND_ADDRESS=0.0.0.0
USER 10001
EXPOSE 8081
ENTRYPOINT ["java","-jar","/app/app.jar"]
