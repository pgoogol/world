-- Stage 4: every verdict of the judge. A proposal is stored in rule_set whether it won or not; this
-- table says which version was current, what was proposed and how the trials went.
--   tick       the tick of the saved state the trials started from
--   trials     per seed: {"seed", "current", "candidate"} scores
create table rule_decision (
    id           bigserial primary key,
    run_id       bigint           not null references run (id),
    tick         bigint           not null,
    current_id   bigint           not null references rule_set (id),
    candidate_id bigint           not null references rule_set (id),
    accepted     boolean          not null,
    wins         int              not null,
    mean_gain    double precision not null,
    trials       jsonb            not null,
    decided_at   timestamptz      not null default now()
);

create index rule_decision_by_run on rule_decision (run_id, tick);
