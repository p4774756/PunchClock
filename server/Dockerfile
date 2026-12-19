# Build from monorepo root (PunchClock/). Render: Dockerfile Path = server/Dockerfile
FROM maven:3.9-eclipse-temurin-11 AS build
WORKDIR /app

COPY pom.xml .
COPY shared/pom.xml shared/pom.xml
# 根 pom 仍列出 client 模組，必須留下 pom 讓 Maven 能讀 reactor。
# 桌面端改從 GitHub Release 下載，所以不複製 client 原始碼、也不打進映像。
COPY client/pom.xml client/pom.xml
# #1361 外掛 API、外掛與 client-dist 模組也只需要 pom，reactor 才讀得到。
COPY plugin-api/pom.xml plugin-api/pom.xml
COPY plugins/pom.xml plugins/pom.xml
COPY plugins/taiwan-id/pom.xml plugins/taiwan-id/pom.xml
COPY plugins/pdf-tagger/pom.xml plugins/pdf-tagger/pom.xml
COPY plugins/git-tools/pom.xml plugins/git-tools/pom.xml
COPY plugins/schedule/pom.xml plugins/schedule/pom.xml
COPY plugins/peer-transfer/pom.xml plugins/peer-transfer/pom.xml
COPY plugins/dosbox/pom.xml plugins/dosbox/pom.xml
COPY client-dist/pom.xml client-dist/pom.xml
COPY server/pom.xml server/pom.xml
# Maven 依賴快取：只用上面的 pom.xml 先抓依賴，改 shared/src 或 server/src 不會讓這一層失效，
# 之後的 package 直接用 /root/.m2，不會每次重抓 Maven Central（避免 429）。
# 不用 dependency:go-offline：實測它漏抓 shade 階段才解析的 org.jetbrains:annotations:13.0、slf4j-api 2.0.9 的 pom。
# 改用空的 shared/server 原始碼跑一次跟下面完全相同的 package，抓齊依賴後清掉空的 target。
RUN mkdir -p shared/src/main/java server/src/main/java \
    && mvn -B -pl shared,server package -Dmaven.test.skip=true -P '!git-commit-time,!client-tests' \
    && rm -rf shared/target server/target

COPY shared/src shared/src
COPY server/src server/src

# -pl shared,server：不要 also-make client（沒有原始碼，且會把 Playwright 打進多餘的 shade jar）。
# -P !client-tests：不要解析 server 對 punchclock-client 的測試依賴（-Dmaven.test.skip 仍會解析）。
# -Dmaven.test.skip：略過測試編譯。
RUN mvn -pl shared,server package -Dmaven.test.skip=true -P '!git-commit-time,!client-tests'

FROM eclipse-temurin:11-jre-jammy
WORKDIR /app

# 系統中文字型：伺服器端繪圖遇到中文時不會變方塊（PDF 標籤工具已在 #1276 移到 SysHelper）。
RUN apt-get update \
    && apt-get install -y --no-install-recommends fonts-noto-cjk fontconfig \
    && rm -rf /var/lib/apt/lists/*

COPY --from=build /app/server/target/punchclock-server.jar app.jar

ENV PORT=3000
# 512MB 機器：heap 約 256MB，其餘留給 metaspace／執行緒／寫檔時的 page cache，避免整個容器被 OOM kill。
# 傳檔是串流落地，不需要大 heap。
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50.0"
EXPOSE 3000

# Render Persistent Disk 掛載點（需在 Render Dashboard 設定 1GB disk 掛載到 /var/data）
# 照片與傳檔會自動使用此目錄；本地開發時若目錄不存在則 fallback 到 tmpdir／記憶體
VOLUME ["/var/data"]

CMD ["java", "-jar", "app.jar"]