FROM eclipse-temurin:21-jre
WORKDIR /opt/smartmeal
COPY application/build/libs/*-SNAPSHOT.jar application.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "application.jar"]
