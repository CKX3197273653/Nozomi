# ============================================================
# 阶段 1：构建
# ============================================================
FROM maven:3.9-eclipse-temurin-25 AS builder

WORKDIR /build

# 容器里没有宿主机的 ~/.m2/settings.xml，不配国内 mirror 会走 Maven Central。
# 实测本机到 docker.io 约 30KB/s（42MB 拉了 1424s），仓库源同样惨，第一次构建会卡死在这里。
COPY maven-settings.xml /root/.m2/settings.xml

COPY pom.xml .
# cache mount 只挂 repository 子目录 —— 挂 /root/.m2 会把上面的 settings.xml 遮掉，mirror 直接失效。
# 缓存不落镜像层，但跨构建复用：改代码后重建不再重下依赖。
RUN --mount=type=cache,target=/root/.m2/repository mvn -B dependency:go-offline

# 再复制源码并打包
COPY src ./src
RUN --mount=type=cache,target=/root/.m2/repository mvn -B clean package -DskipTests

# ============================================================
# 阶段 2：运行
# ============================================================
FROM eclipse-temurin:25-jre

WORKDIR /app

# OCR :安装 Tesseract和中文包
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-chi-sim \
    && rm -rf /var/lib/apt/lists/*

COPY --from=builder /build/target/*.jar app.jar

# PDF 模板 + 文案 + 字体放在 jar 外，改文案不用重新打包
COPY .config/pdf /app/.config/pdf

# 时区
ENV TZ=Asia/Shanghai

#声明端口
EXPOSE 8080

#启动命令
#--enable-native-access=ALL-UNNAMED：JDK 24+ 收紧原生库访问，不开会逐条刷 warning；
#Rerank 的 onnxruntime 是 JNI 原生库，需显式放行（不影响功能，只消噪音）
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "app.jar"]

