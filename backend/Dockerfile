FROM eclipse-temurin:21-jre-alpine

LABEL maintainer="TaoXianyu <env-monitor@qingdao-city>" \
      description="基于物联网与 AI 的室内环境监测与云端预警系统后端服务"

RUN apk add --no-cache tzdata curl \
    && cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime \
    && echo "Asia/Shanghai" > /etc/timezone \
    && mkdir -p /app/uploadPath /home/ruoyi/logs

WORKDIR /app

COPY zzyl-admin/target/zzyl-admin.jar /app/app.jar

EXPOSE 8080

HEALTHCHECK --interval=20s --timeout=5s --start-period=45s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:8080/iot/onenet/notify?msg=ok" || exit 1

ENV JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -Dspring.profiles.active=prod -jar /app/app.jar"]
