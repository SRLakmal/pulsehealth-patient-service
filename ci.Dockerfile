FROM eclipse-temurin:17-jre-noble@sha256:f6a19c1962bad247c71c7a265ea3bd4798a09791fd09b5b43ef91cca6c70902e
# Keep the Java 17 runtime on Ubuntu 24.04 and apply the shadow security update (USN-9867-1).
RUN apt-get -o APT::Update::Error-Mode=any update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends --only-upgrade login passwd \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY target/patient-service.jar app.jar
COPY target/Health.class Health.class
COPY aws/sydney-rds.crt sydney-rds.crt
ENV BIND_ADDRESS=0.0.0.0
USER 10001
EXPOSE 8081
ENTRYPOINT ["java","-jar","/app/app.jar"]
