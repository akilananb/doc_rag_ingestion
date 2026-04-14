package io.creditiq.staging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;

/**
 * StagingStore implementation that persists document bytes as files on a local (or
 * NFS-mounted) filesystem path.
 *
 * <p>Designed for development and single-node environments where both
 * {@code IngestionGatewayService} (JVM) and {@code ParsingWorker} (Python) mount the same
 * directory — e.g. a Docker Compose NFS volume at {@code /mnt/nas}.
 *
 * <p>Staging keys have the form: {@code fs/<documentId>/<uuid>}
 * The key maps directly to a relative path under {@code rootPath}:
 * {@code <rootPath>/fs/<documentId>/<uuid>}
 *
 * <p><b>Not recommended for production</b> — use {@link ObjectStoreStagingStore} or
 * {@link DatabaseBlobStagingStore} instead. NFS mounts have split-brain and
 * consistency risks under concurrent access.
 */
public class FilesystemStagingStore implements StagingStore {

    private static final Logger log = LoggerFactory.getLogger(FilesystemStagingStore.class);

    private final Path rootPath;

    /**
     * @param rootPath absolute path to the mount point (e.g. {@code /mnt/nas}).
     *                 The directory must already exist and be writable.
     */
    public FilesystemStagingStore(Path rootPath) {
        this.rootPath = rootPath.toAbsolutePath().normalize();
    }

    @Override
    public String write(String documentId, byte[] content, String mimeType) throws StagingException {
        String stagingKey = "fs/" + StagingStore.sanitizeKey(documentId) + "/" + UUID.randomUUID();
        Path target = resolve(stagingKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            log.debug("Staged {} bytes at path={}", content.length, target);
            return stagingKey;
        } catch (IOException e) {
            throw new StagingException("Failed to write staging file: " + target, e);
        }
    }

    @Override
    public byte[] read(String stagingKey) throws StagingException {
        Path target = resolve(stagingKey);
        try {
            return Files.readAllBytes(target);
        } catch (NoSuchFileException e) {
            throw new StagingException("Staging key not found: " + stagingKey, e);
        } catch (IOException e) {
            throw new StagingException("Failed to read staging file: " + target, e);
        }
    }

    @Override
    public void delete(String stagingKey) throws StagingException {
        Path target = resolve(stagingKey);
        try {
            Files.deleteIfExists(target);
            log.debug("Deleted staging file path={}", target);
        } catch (IOException e) {
            throw new StagingException("Failed to delete staging file: " + target, e);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Resolve a staging key to an absolute path under rootPath.
     * Guards against path traversal: the resolved path must remain under rootPath.
     */
    private Path resolve(String stagingKey) throws StagingException {
        Path resolved = rootPath.resolve(stagingKey).normalize();
        if (!resolved.startsWith(rootPath)) {
            throw new StagingException("Staging key escapes root path (path traversal): " + stagingKey);
        }
        return resolved;
    }
}
