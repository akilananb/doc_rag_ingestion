package io.creditiq.ingestion.trigger;

/** Discriminator for how an ingestion workflow was initiated. */
public enum TriggerType {
    EVENT,
    POLL,
    MANUAL
}
