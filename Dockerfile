FROM eclipse-temurin:21-jre

WORKDIR /app

COPY target/universal/stage /app

EXPOSE 8080

CMD ["bin/attendance-system"]
