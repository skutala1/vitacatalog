-- Results of backfill jobs, and the suggestions that wait for a person's decision (ADR 0012).
-- Append-only once applied: change the schema with a new migration, never by editing this file.

ALTER TABLE backfill_job
    DROP CONSTRAINT backfill_job_status_valid,
    ADD CONSTRAINT backfill_job_status_valid CHECK (status IN ('submitting', 'running', 'completed', 'failed')),
    DROP CONSTRAINT backfill_job_failure_reason_valid,
    ADD CONSTRAINT backfill_job_failure_reason_valid
        CHECK (failure_reason IN ('submission-refused', 'submission-unclear', 'results-unavailable'));

-- The API checks these too. The character list is what Java's \s matches.
ALTER TABLE backfill_item
    ADD CONSTRAINT backfill_item_label_text_not_blank CHECK (label_text ~ '[^ \t\n\v\f\r]'),
    ADD CONSTRAINT backfill_item_product_type_format CHECK (product_type ~ '^[a-z0-9]+(-[a-z0-9]+)*$');

-- What became of a label. No row: there is no result yet.
CREATE TABLE backfill_result (
    id          uuid         PRIMARY KEY,
    item_id     uuid         NOT NULL REFERENCES backfill_item (id),
    outcome     text         NOT NULL,
    -- The model that answered.
    model       varchar(100),
    -- Answers that failed a check: [{"attributeCode": ..., "reason": ...}]
    rejected    jsonb        NOT NULL,
    created_at  timestamptz  NOT NULL,

    -- Two instances of the service can collect the same batch. Only one result is kept.
    CONSTRAINT backfill_result_once_per_item UNIQUE (item_id),
    CONSTRAINT backfill_result_outcome_valid
        CHECK (outcome IN ('read', 'declined', 'unusable-answer', 'error', 'expired', 'canceled')),
    CONSTRAINT backfill_result_rejected_is_list CHECK (jsonb_typeof(rejected) = 'array')
);

CREATE TABLE backfill_suggestion (
    id              uuid          PRIMARY KEY,
    item_id         uuid          NOT NULL REFERENCES backfill_item (id),
    attribute_code  varchar(60)   NOT NULL,
    level           text          NOT NULL,
    value           jsonb         NOT NULL,
    quote           varchar(10000) NOT NULL,
    status          text          NOT NULL,
    decided_at      timestamptz,
    version         bigint        NOT NULL,
    created_at      timestamptz   NOT NULL,

    -- Also the index for reading an item's suggestions.
    CONSTRAINT backfill_suggestion_once_per_attribute UNIQUE (item_id, attribute_code),
    CONSTRAINT backfill_suggestion_level_valid CHECK (level IN ('product', 'variant')),
    CONSTRAINT backfill_suggestion_status_valid CHECK (status IN ('pending', 'accepted', 'rejected')),
    CONSTRAINT backfill_suggestion_decided_has_time CHECK ((status = 'pending') = (decided_at IS NULL))
);
