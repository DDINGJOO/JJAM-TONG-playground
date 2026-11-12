FROM eclipse-temurin:21.0.13_9-jre-noble@sha256:0d57a8e90c2bb844c5a8e1b2b71e11eff06dad7edcfd803cd21ed4ae203b2515
ARG MODULE
ARG BUILD_ID=sandbox-b1
WORKDIR /app
COPY .local/artifacts/${BUILD_ID}/${MODULE}.jar /app/app.jar
COPY .local/artifacts/${BUILD_ID}/${MODULE}.properties /app/evidence.properties
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-XX:MaxRAMPercentage=60","-jar","/app/app.jar"]
