package org.smart.meal.pricing.scraper;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.sync.PricingProperties;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class WoltTransportTest {

    @Test
    void timeoutIncludesAStalledResponseBody() throws Exception {
        var transport = new WoltTransport(new PricingProperties(null, null,
                new PricingProperties.Http(null, null, "SmartMealTest"), null));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 100);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                started.countDown();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            assertTimeout(Duration.ofSeconds(3), () -> {
                assertThatThrownBy(() -> transport.fetch(uri, Duration.ofSeconds(1)))
                        .isInstanceOf(HttpTimeoutException.class);
            });
            assertThat(started.getCount()).isZero();
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
