package io.creditiq.ingestion.staging;

import io.creditiq.staging.StagingException;
import io.creditiq.staging.StagingStore;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Decorator that adds Micrometer metrics to any {@link StagingStore} delegate without
 * modifying the delegate implementations.
 *
 * <p>Metrics emitted:
 * <ul>
 *   <li>{@code staging.write.seconds} — latency + byte count per write</li>
 *   <li>{@code staging.read.seconds}  — latency per read</li>
 *   <li>{@code staging.delete.seconds} — latency per delete</li>
 * </ul>
 *
 * <p>Wired conditionally in {@link io.creditiq.ingestion.config.StagingStoreConfig} around
 * whichever backend is selected at boot time.
 */
public class MetricsStagingStore implements StagingStore {

    private final StagingStore delegate;
    private final Timer writeTimer;
    private final Timer readTimer;
    private final Timer deleteTimer;

    public MetricsStagingStore(StagingStore delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.writeTimer  = Timer.builder("staging.write.seconds")
                .description("Time to write bytes to the staging store")
                .register(registry);
        this.readTimer   = Timer.builder("staging.read.seconds")
                .description("Time to read bytes from the staging store")
                .register(registry);
        this.deleteTimer = Timer.builder("staging.delete.seconds")
                .description("Time to delete a staged entry")
                .register(registry);
    }

    @Override
    public String write(String documentId, byte[] content, String mimeType) throws StagingException {
        try {
            return writeTimer.recordCallable(() -> delegate.write(documentId, content, mimeType));
        } catch (StagingException se) {
            throw se;
        } catch (Exception e) {
            throw new StagingException("write failed: " + documentId, e);
        }
    }

    @Override
    public byte[] read(String stagingKey) throws StagingException {
        try {
            return readTimer.recordCallable(() -> delegate.read(stagingKey));
        } catch (StagingException se) {
            throw se;
        } catch (Exception e) {
            throw new StagingException("read failed: " + stagingKey, e);
        }
    }

    @Override
    public void delete(String stagingKey) throws StagingException {
        try {
            deleteTimer.recordCallable(() -> { delegate.delete(stagingKey); return null; });
        } catch (StagingException se) {
            throw se;
        } catch (Exception e) {
            throw new StagingException("delete failed: " + stagingKey, e);
        }
    }
}
