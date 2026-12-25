# Build the auxiliary command against the exact dependencies and WebP codec already on the VDS.
ARG APP
FROM ${APP} AS release
FROM eclipse-temurin:21-jdk AS compiler
WORKDIR /job
COPY --from=release /opt/smartmeal/application.jar app.jar
RUN jar xf app.jar BOOT-INF/lib BOOT-INF/classes
COPY src/Cover*.java ./
RUN javac --release 21 -encoding UTF-8 -proc:none -cp 'BOOT-INF/lib/*:BOOT-INF/classes' -d /classes Cover*.java

FROM release
COPY --from=compiler /classes /opt/smartmeal/worker
USER 10001:10001
ENTRYPOINT ["java","-Xmx768m","-Djava.awt.headless=true","-Djna.boot.library.path=/opt/smartmeal","-Dloader.path=/opt/smartmeal/worker/","-Dloader.main=org.smart.meal.catalog.importer.CoverSearch","-cp","application.jar","org.springframework.boot.loader.launch.PropertiesLauncher"]
