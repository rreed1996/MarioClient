-- Live sync for the shared setup: run once in the Supabase project of the shared setup (SQL Editor),
-- after etc/phone/setup.sql. Safe to run again.
-- Every change gets a number in the order it reached the database and the database's own time, whoever
-- made it, so the computers' clocks don't matter. A change that replaces one its sender hadn't seen
-- is kept in kv_clashes.

alter table public.kv add column if not exists rev bigint;
alter table public.kv add column if not exists seen bigint;
create sequence if not exists public.kv_rev;
update public.kv set rev = nextval('public.kv_rev') where rev is null;
create index if not exists kv_rev on public.kv (rev);

create table if not exists public.kv_clashes (
  id bigint generated always as identity primary key,
  scope text not null,
  profile text not null,
  key text not null,
  lost text,
  lost_by text,
  lost_at timestamptz,
  kept text,
  kept_by text,
  at timestamptz not null default now()
);
alter table public.kv_clashes enable row level security;
revoke all on public.kv_clashes from public, anon, authenticated;
grant select, insert, delete on public.kv_clashes to service_role;

create or replace function public.kv_stamp() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if tg_op = 'UPDATE' then
    -- Sent again unchanged: no change.
    if new.value is not distinct from old.value and new.deleted = old.deleted and old.rev is not null then
      new.rev := old.rev;
      new.updated_at := old.updated_at;
      new.updated_by := old.updated_by;
      new.seen := null;
      return new;
    end if;
  end if;
  -- One writer at a time, so the numbers are in the order the changes can be read.
  perform pg_advisory_xact_lock(739155);
  if tg_op = 'UPDATE' then
    if new.seen is not null and old.rev > new.seen and old.updated_by is distinct from new.updated_by then
      insert into public.kv_clashes (scope, profile, key, lost, lost_by, lost_at, kept, kept_by)
        values (old.scope, old.profile, old.key, case when old.deleted then null else to_jsonb(old.value) #>> '{}' end, old.updated_by, old.updated_at,
                case when new.deleted then null else to_jsonb(new.value) #>> '{}' end, new.updated_by);
      delete from public.kv_clashes where at < now() - interval '30 days';
    end if;
  end if;
  new.rev := nextval('public.kv_rev');
  new.updated_at := date_trunc('milliseconds', clock_timestamp());
  -- An insert that turns into an update comes through here first and still needs its seen.
  if tg_op = 'UPDATE' then
    new.seen := null;
  end if;
  return new;
end $$;
revoke execute on function public.kv_stamp() from public, anon, authenticated;

drop trigger if exists kv_stamp on public.kv;
create trigger kv_stamp before insert or update on public.kv for each row execute function public.kv_stamp();

-- The phone's way to the same records. Charter Secrets stay on the computers.

-- Records changed after number p_since (0: all that exist), up to 2000 at a time; "more" says to ask again from "rev".
-- "secretnets": every network that has a Charter Secret, by name only, in full each time.
create or replace function public.sync_pull(p_token text, p_since bigint default 0) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare v_rows jsonb; v_rev bigint; v_n int;
begin
  perform public.remote_phone(p_token);
  select coalesce(jsonb_agg(jsonb_build_object('file', substr(t.scope, 6), 'key', t.key, 'value', case when t.deleted then null else to_jsonb(t.value) #>> '{}' end,
           'rev', t.rev, 'at', t.updated_at, 'by', t.updated_by) order by t.rev), '[]'::jsonb), max(t.rev), count(*)
    into v_rows, v_rev, v_n
    from (select k.* from public.kv k
          where k.rev > coalesce(p_since, 0) and k.profile = '' and starts_with(k.scope, 'file:')
            and not (starts_with(k.scope, 'file:nav-') and starts_with(k.key, 'S:'))
            and (coalesce(p_since, 0) > 0 or not k.deleted)
          order by k.rev limit 2000) t;
  return jsonb_build_object('rev', coalesce(v_rev, coalesce(p_since, 0)), 'more', v_n = 2000, 'rows', v_rows,
    'secretnets', coalesce((select jsonb_agg(distinct substr(k.key, 3)) from public.kv k
      where starts_with(k.scope, 'file:nav-') and k.profile = '' and starts_with(k.key, 'S:') and not k.deleted), '[]'::jsonb),
    'format', (select to_jsonb(k.value) #>> '{}' from public.kv k where k.scope = 'meta' and k.profile = '' and k.key = 'format'));
end $$;

-- Saves records: file, key, value (null: deleted) and seen, the number the phone last had for that record (0: none).
create or replace function public.sync_push(p_token text, p_rows jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare r record; v uuid; v_by text; v_rev bigint := 0; v_one bigint;
begin
  v := public.remote_phone(p_token);
  select 'phone:' || p.name into v_by from public.remote_phones p where p.id = v;
  if jsonb_typeof(p_rows) is distinct from 'array' or jsonb_array_length(p_rows) > 500 then
    raise exception 'not a list of up to 500 records' using errcode = 'PT400';
  end if;
  for r in select x->>'file' as f, x->>'key' as k, x->>'value' as v, (x->>'seen')::bigint as s from jsonb_array_elements(p_rows) as t(x) loop
    if r.f is null or r.f !~ '^[A-Za-z0-9_.-]{1,80}[.]txt$' or r.k is null or length(r.k) = 0 or length(r.k) > 300 or length(r.v) > 200000
       or (starts_with(r.f, 'nav-') and starts_with(r.k, 'S:')) then
      raise exception 'record % does not fit', left(coalesce(r.k, 'without a key'), 60) using errcode = 'PT400';
    end if;
    insert into public.kv as t (scope, profile, key, value, deleted, updated_at, updated_by, seen)
      values ('file:' || r.f, '', r.k, to_jsonb(r.v), r.v is null, now(), v_by, coalesce(r.s, 0))
      on conflict (scope, profile, key) do update set value = excluded.value, deleted = excluded.deleted, updated_at = excluded.updated_at,
        updated_by = excluded.updated_by, seen = excluded.seen
      returning t.rev into v_one;
    v_rev := greatest(v_rev, v_one);
  end loop;
  return jsonb_build_object('rev', v_rev);
end $$;

revoke execute on function public.sync_pull(text, bigint), public.sync_push(text, jsonb) from public, authenticated;
grant execute on function public.sync_pull(text, bigint), public.sync_push(text, jsonb) to anon;

notify pgrst, 'reload schema';
