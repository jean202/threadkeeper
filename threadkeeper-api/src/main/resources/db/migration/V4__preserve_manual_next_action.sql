alter table threads add column next_action_manually_set boolean not null default false;

-- Conservatively retain actions on threads edited after their last imported activity.
update threads t set next_action_manually_set = true
where exists (select 1 from source_sessions s where s.thread_id = t.id)
  and t.last_activity_at > (select max(s.last_activity_at) from source_sessions s where s.thread_id = t.id)
  and t.updated_at > (select max(s.imported_at) from source_sessions s where s.thread_id = t.id);
