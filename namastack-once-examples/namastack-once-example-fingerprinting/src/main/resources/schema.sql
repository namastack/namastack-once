CREATE TABLE demo_payment (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency CHAR(3) NOT NULL
);
