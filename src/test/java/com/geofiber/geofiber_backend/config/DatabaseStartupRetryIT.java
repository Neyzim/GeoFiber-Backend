package com.geofiber.geofiber_backend.config;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.sql.Connection;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O pooler da hospedagem às vezes derruba a conexão durante a subida. Com a configuração da aplicação,
 * o pool insiste em vez de desistir na primeira queda (docs/PUBLICAR.md, seção 8.6).
 */
class DatabaseStartupRetryIT extends IntegrationTest {
    private static final int DROPPED = 4;

    @Autowired
    private DataSource dataSource;

    @Test
    void keepsTryingWhenTheFirstConnectionsAreDropped() throws Exception {
        HikariDataSource app = (HikariDataSource) dataSource;
        URI database = URI.create(app.getJdbcUrl().substring("jdbc:".length()));
        AtomicInteger connections = new AtomicInteger();
        try (ServerSocket proxy = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            new Thread(() -> serve(proxy, database, connections)).start();

            HikariConfig config = new HikariConfig();
            config.setJdbcUrl("jdbc:postgresql://127.0.0.1:" + proxy.getLocalPort() + database.getPath());
            config.setUsername(app.getUsername());
            config.setPassword(app.getPassword());
            config.setMaximumPoolSize(1);
            config.setInitializationFailTimeout(app.getInitializationFailTimeout());

            try (HikariDataSource pool = new HikariDataSource(config); Connection connection = pool.getConnection()) {
                assertThat(connection.isValid(5)).isTrue();
            }
        }
        assertThat(connections.get()).isGreaterThan(DROPPED);
    }

    /** Fecha as primeiras conexões na cara do cliente; as seguintes passam para o banco. */
    private static void serve(ServerSocket proxy, URI database, AtomicInteger connections) {
        while (!proxy.isClosed()) {
            try {
                Socket client = proxy.accept();
                if (connections.incrementAndGet() <= DROPPED) {
                    client.close();
                    continue;
                }
                Socket server = new Socket(database.getHost(), database.getPort());
                pipe(client, server);
                pipe(server, client);
            } catch (IOException closed) {
                // O teste terminou ou o cliente desistiu.
            }
        }
    }

    private static void pipe(Socket from, Socket to) {
        new Thread(() -> {
            try (from; to) {
                from.getInputStream().transferTo(to.getOutputStream());
            } catch (IOException closed) {
                // Fim da conexão.
            }
        }).start();
    }
}
