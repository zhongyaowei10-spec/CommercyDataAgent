FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
