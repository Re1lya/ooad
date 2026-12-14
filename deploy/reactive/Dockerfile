# 在打包上下文根目录构建，使用预先完成验证的响应式 JAR。
ARG JAVA_IMAGE=swr.cn-north-4.myhuaweicloud.com/oomall-javaee/openjdk:21-alpine
FROM ${JAVA_IMAGE}

RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --chown=app:app reactive-identity-service/target/reactive-identity-service-0.0.1-SNAPSHOT.jar /app/app.jar
USER app
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
