-- Spring Modulith 2.1 JPA 이벤트 기록. 처리하지 못한 이벤트가 남아 재시작 때 다시 발행된다.
-- serialized_event는 TEXT: EUNOIA에서 VARCHAR(255)라 긴 이벤트가 저장되지 못했다.
CREATE TABLE event_publication
(
    id                     UUID                        NOT NULL,
    publication_date       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    completion_date        TIMESTAMP(6) WITH TIME ZONE,
    last_resubmission_date TIMESTAMP(6) WITH TIME ZONE,
    completion_attempts    INTEGER                     NOT NULL,
    status                 VARCHAR(32),
    listener_id            TEXT                        NOT NULL,
    event_type             TEXT                        NOT NULL,
    serialized_event       TEXT                        NOT NULL,
    PRIMARY KEY (id)
);

CREATE INDEX event_publication_completion_date_idx ON event_publication (completion_date);
