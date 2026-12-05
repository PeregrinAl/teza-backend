FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY app.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-Xms64m", "-Xmx512m", "-XX:MaxMetaspaceSize=256m", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
