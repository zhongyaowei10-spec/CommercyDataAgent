FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
# 新建命名卷时继承该目录的属主与演示图片，避免非 root 应用无法写入图片目录。
RUN mkdir -p /var/lib/commerce/media /var/lib/commerce/logs
COPY demo/media/ /var/lib/commerce/media/
RUN chown -R 10001:10001 /var/lib/commerce/media /var/lib/commerce/logs
COPY backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
