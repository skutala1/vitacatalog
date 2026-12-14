-- Backfill jobs and the labels they read (ADR 0012).
-- Append-only once applied: change the schema with a new migration, never by editing this file.

CREATE TABLE backfill_job (
    id              uuid         PRIMARY KEY,
    status          text         NOT NULL,
    failure_reason  text,
    -- Anthropic's id of the batch.
    batch_id        varchar(100),
    item_count      integer      NOT NULL,
    version         bigint       NOT NULL,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,

    CONSTRAINT backfill_job_status_valid CHECK (status IN ('submitting', 'running', 'failed')),
    CONSTRAINT backfill_job_failure_reason_valid
        CHECK (failure_reason IN ('submission-refused', 'submission-unclear')),
    CONSTRAINT backfill_job_failed_has_reason CHECK ((status = 'failed') = (failure_reason IS NOT NULL)),
    CONSTRAINT backfill_job_running_has_batch CHECK (status <> 'running' OR batch_id IS NOT NULL),
    CONSTRAINT backfill_job_item_count_range CHECK (item_count BETWEEN 1 AND 100)
);

-- One open job at a time, which limits what a backfill can cost.
CREATE UNIQUE INDEX backfill_job_one_open ON backfill_job ((true)) WHERE status IN ('submitting', 'running');

CREATE TABLE backfill_item (
    -- Also the request's custom_id in the batch: results come back in any order.
    id            uuid          PRIMARY KEY,
    job_id        uuid          NOT NULL REFERENCES backfill_job (id),
    -- A product of catalog-service. Not checked here.
    product_id    uuid          NOT NULL,
    product_type  varchar(60)   NOT NULL,
    label_text    varchar(10000) NOT NULL,

    -- Also the index for reading a job's items.
    CONSTRAINT backfill_item_once_per_job UNIQUE (job_id, product_id)
);
