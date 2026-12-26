alter table support_tickets add column escalated boolean not null default false, add column agent_id text references users;
create table case_messages(id bigserial primary key,ticket_id text references support_tickets not null,actor text not null references users,
kind text not null check(kind in ('MESSAGE','ESCALATE','TAKEOVER','RESOLVED')),message text not null,sent_at timestamptz default clock_timestamp());
create index case_thread on case_messages(ticket_id,id);
