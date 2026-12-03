FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
COPY receipts receipts
RUN mvn -q -f receipts/pom.xml package
FROM eclipse-temurin:25-jre-noble
RUN apt-get update && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-ukr poppler-utils && rm -rf /var/lib/apt/lists/*
COPY --from=build /src/receipts/target/receipts-1.0-SNAPSHOT.jar /app.jar
ENTRYPOINT ["java","-jar","/app.jar"]
