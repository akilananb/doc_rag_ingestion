package io.creditiq.staging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * StagingStore implementation that persists document bytes in the application
 * PostgreSQL database using the {@code document_staging} table (bytea column).
 *
 * <p>This is the default backend. It requires no extra infrastructure — bytes are
 * stored alongside the rest of the application data in the same PostgreSQL instance.
 * The table schema is managed by Flyway migration {@code V003__document_staging.sql}.
 *
 * <p>Staging keys have the form: {@code db/<documentId>/<uuid>}
 */
public class DatabaseBlobStagingStore implements StagingStore {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBlobStagingStore.class);

    private final DataSource dataSource;
    private final long ttlHours;

    /** Use the default 24-hour TTL. */
    public DatabaseBlobStagingStore(DataSource dataSource) {
        this(dataSource, DEFAULT_TTL_HOURS);
    }

    /** Use a custom TTL. */
    public DatabaseBlobStagingStore(DataSource dataSource, long ttlHours) {
        this.dataSource = dataSource;
        this.ttlHours = ttlHours;
    }

    /** Fallback TTL: staging entries that are never explicitly deleted expire after 24 hours. */
    public static final long DEFAULT_TTL_HOURS = 24;

    @Override
    public String write(String documentId, byte[] content, String mimeType) throws StagingException {
        String stagingKey = "db/" + StagingStore.sanitizeKey(documentId) + "/" + UUID.randomUUID();
        Timestamp expiresAt = Timestamp.from(Instant.now().plus(ttlHours, ChronoUnit.HOURS));
        String sql = """
                INSERT INTO document_staging (staging_key, content, mime_type, expires_at)
                VALUES (?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, stagingKey);
            ps.setBytes(2, content);
            ps.setString(3, mimeType);
            ps.setTimestamp(4, expiresAt);
            ps.executeUpdate();
            log.debug("Staged {} bytes under key={} expires_at={}", content.length, stagingKey, expiresAt);
            return stagingKey;
        } catch (SQLException e) {
            throw new StagingException("Failed to write staging entry: " + stagingKey, e);
        }
    }

    @Override
    public byte[] read(String stagingKey) throws StagingException {
        String sql = "SELECT content FROM document_staging WHERE staging_key = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, stagingKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new StagingException("Staging key not found: " + stagingKey);
                }
                return rs.getBytes("content");
            }
        } catch (SQLException e) {
            throw new StagingException("Failed to read staging entry: " + stagingKey, e);
        }
    }

    @Override
    public void delete(String stagingKey) throws StagingException {
        String sql = "DELETE FROM document_staging WHERE staging_key = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, stagingKey);
            int rows = ps.executeUpdate();
            log.debug("Deleted staging key={} ({} rows affected)", stagingKey, rows);
            // idempotent: 0 rows deleted is not an error
        } catch (SQLException e) {
            throw new StagingException("Failed to delete staging entry: " + stagingKey, e);
        }
    }

    @Override
    public int deleteExpired() throws StagingException {
        String sql = "DELETE FROM document_staging WHERE expires_at IS NOT NULL AND expires_at < CURRENT_TIMESTAMP";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int rows = ps.executeUpdate();
            log.info("Staging GC: deleted {} expired entries", rows);
            return rows;
        } catch (SQLException e) {
            throw new StagingException("Failed to sweep expired staging entries", e);
        }
    }
}
