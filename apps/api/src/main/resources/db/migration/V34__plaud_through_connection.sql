-- A meeting recorder may keep a Plaud account's meetings through the workspace's Plaud connection in Settings ›
-- Connections, with that connection's sign-in, instead of a sign-in of its own (ADR 0034). Such a sign-in, and the
-- source it is given to, name the connection and hold no tokens. No foreign key: the connection lives in the
-- connectors module, and a source whose connection is gone is signed out until a person signs in again.

alter table plaud_sign_ins
    add column connection_id uuid,
    alter column state drop not null,
    alter column verifier_sealed drop not null,
    add constraint plaud_sign_ins_own_or_connection check (
        (connection_id is null and state is not null and verifier_sealed is not null)
        or (connection_id is not null and state is null and verifier_sealed is null and tokens_sealed is null));

alter table plaud_account_tokens
    add column connection_id uuid,
    alter column tokens_sealed drop not null,
    add constraint plaud_account_tokens_own_or_connection check (
        (connection_id is null) <> (tokens_sealed is null));
