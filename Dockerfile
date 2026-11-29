# EDUAI (Java + Spring Boot) — one container with the website and the API.
# Works on Render (render.yaml), Railway, Fly.io or any VPS with Docker:
#   docker build -t eduai .
#   docker run -p 8080:8080 --env-file .env eduai
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY server/.mvn server/.mvn
COPY server/mvnw server/pom.xml server/
RUN sed -i 's/\r$//' server/mvnw && chmod +x server/mvnw && cd server && ./mvnw -q dependency:go-offline
COPY server/src server/src
COPY public public
RUN cd server && ./mvnw -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 eduai
COPY --from=build /src/server/target/eduai.jar app.jar
USER eduai
ENV PORT=8080
# Memory settings come from JAVA_OPTS (render.yaml sets small-server values for the free plan).
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
CMD ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
