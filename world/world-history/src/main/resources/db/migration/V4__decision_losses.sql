-- Stage 4: a verdict counts the pairs the candidate lost; a tie is neither a win nor a loss.
alter table rule_decision add column losses int not null default 0;
