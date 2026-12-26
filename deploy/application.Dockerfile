FROM eclipse-temurin:21-jre AS runtime
RUN apt-get update && apt-get install -y --no-install-recommends libwebp7 && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/smartmeal

# Compose mounts /tmp noexec. Install JNA and OR-Tools from the exact jars packaged by Gradle.
FROM runtime AS natives
RUN apt-get update && apt-get install -y --no-install-recommends unzip
COPY application/build/libs/*-SNAPSHOT.jar application.jar
RUN case "$(uname -m)" in x86_64) arch=x86-64 ;; aarch64) arch=aarch64 ;; *) exit 1 ;; esac && \
    unzip -p application.jar 'BOOT-INF/lib/jna-[0-9]*.jar' > jna.jar && \
    unzip -p jna.jar "com/sun/jna/linux-$arch/libjnidispatch.so" > libjnidispatch.so && \
    unzip -p application.jar "BOOT-INF/lib/ortools-linux-$arch-*.jar" > ortools.jar && \
    unzip -qj ortools.jar "ortools-linux-$arch/*.so*" -d ortools && \
    test -s ortools/libjniortools.so

FROM runtime
LABEL io.smartmeal.cover-queue="1"
COPY --from=natives /opt/smartmeal/libjnidispatch.so ./
COPY --from=natives /opt/smartmeal/ortools/ ./ortools/
COPY application/build/libs/*-SNAPSHOT.jar application.jar
USER 10001:10001
ENTRYPOINT ["java", "-Djna.boot.library.path=/opt/smartmeal", "-Djava.library.path=/opt/smartmeal/ortools", "-jar", "application.jar"]
