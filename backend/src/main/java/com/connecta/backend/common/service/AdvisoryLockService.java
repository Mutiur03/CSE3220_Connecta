package com.connecta.backend.common.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.function.Supplier;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AdvisoryLockService {
    public interface Lease extends AutoCloseable {
        @Override
        void close();
    }

    private final Supplier<DataSource> dataSource;

    @Autowired
    public AdvisoryLockService(ObjectProvider<DataSource> dataSource) {
        this(dataSource::getObject);
    }

    protected AdvisoryLockService(Supplier<DataSource> dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<Lease> tryLock(String name) {
        long key = keyOf(name);
        Connection connection = open();
        try {
            if (!tryAdvisoryLock(connection, key)) {
                connection.close();
                return Optional.empty();
            }
        } catch (SQLException e) {
            abort(connection);
            throw new DataAccessResourceFailureException("Could not take an advisory lock", e);
        }
        return Optional.of(new Held(connection, key));
    }

    public boolean runExclusively(String name, Runnable body) {
        Optional<Lease> lease = tryLock(name);
        if (lease.isEmpty()) {
            log.debug("Skipped {}: another instance holds its lock", name);
            return false;
        }
        try (Lease held = lease.get()) {
            body.run();
            return true;
        }
    }

    static long keyOf(String name) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private Connection open() {
        try {
            return dataSource.get().getConnection();
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("Could not open a connection for an advisory lock", e);
        }
    }

    private static boolean tryAdvisoryLock(Connection connection, long key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
            statement.setLong(1, key);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() && rows.getBoolean(1);
            }
        }
    }

    private static void abort(Connection connection) {
        try {
            connection.abort(Runnable::run);
        } catch (SQLException | RuntimeException e) {
            log.warn("Could not abort a lock connection: {}", e.getClass().getSimpleName());
        }
    }

    private static final class Held implements Lease {
        private final Connection connection;
        private final long key;
        private boolean released;

        Held(Connection connection, long key) {
            this.connection = connection;
            this.key = key;
        }

        @Override
        public synchronized void close() {
            if (released) {
                return;
            }
            released = true;
            try (PreparedStatement statement = connection.prepareStatement("select pg_advisory_unlock(?)")) {
                statement.setLong(1, key);
                statement.execute();
                connection.close();
            } catch (SQLException e) {
                log.warn("Advisory unlock failed, dropping its connection: {}", e.getClass().getSimpleName());
                abort(connection);
            }
        }
    }
}
