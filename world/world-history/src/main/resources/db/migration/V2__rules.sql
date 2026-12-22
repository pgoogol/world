-- Stage 4: the history of a settlement's rules. Every row is one version of the whole rule set.

--   parent_id      the version this one was proposed from; null for the starting set
--   source         start (the first set), mutation (random change), model (language model), manual (a person)
--   justification  why the proposer thinks the change helps; kept for people, never read by the world
--   rules          the canonical JSON of the set (RuleSetJson.write), validated before it was stored
create table rule_set (
    id            bigserial primary key,
    run_id        bigint      references run (id),
    parent_id     bigint      references rule_set (id),
    version       int         not null check (version >= 0),
    source        text        not null check (source in ('start', 'mutation', 'model', 'manual')),
    justification text        not null,
    rules         jsonb       not null,
    created_at    timestamptz not null default now()
);

create index rule_set_by_run on rule_set (run_id, version);
