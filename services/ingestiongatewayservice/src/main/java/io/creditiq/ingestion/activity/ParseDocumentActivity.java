package io.creditiq.ingestion.activity;

import io.creditiq.ingestion.ParseDocumentRequest;
import io.creditiq.ingestion.ParsedDocument;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * Temporal activity interface for parsing a staged document.
 *
 * <p>Implemented by the Python {@code parsingworker} service. The workflow stubs this interface
 * and routes it to the correct task queue based on the document's MIME type.
 *
 * <p>Task queue constants ({@link #TASK_QUEUE_PDF}, {@link #TASK_QUEUE_DOCX},
 * {@link #TASK_QUEUE_TEXT}) mirror the Python worker registrations in
 * {@code parsingworker/main.py}.
 */
@ActivityInterface
public interface ParseDocumentActivity {

    /** Task queue for PDF documents ({@code application/pdf}). */
    String TASK_QUEUE_PDF  = "pdf-parse-worker";

    /** Task queue for Word documents ({@code application/vnd.openxmlformats-officedocument...}). */
    String TASK_QUEUE_DOCX = "docx-parse-worker";

    /** Task queue for plain text / HTML / fallback. */
    String TASK_QUEUE_TEXT = "text-parse-worker";

    @ActivityMethod
    ParsedDocument parse(ParseDocumentRequest request);
}
