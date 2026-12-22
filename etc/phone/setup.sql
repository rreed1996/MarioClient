-- Phone remote for the Scheduler: run once in the Supabase project of the shared setup (SQL Editor).
-- Safe to run again. The phone only reaches the remote_* functions below, with a token it gets by pairing.

create table if not exists public.remote_pairs (
  code_hash text primary key,
  made timestamptz not null default now()
);
create table if not exists public.remote_phones (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  token_hash text not null unique,
  paired timestamptz not null default now(),
  seen timestamptz not null default now()
);
create table if not exists public.remote_computers (
  computer text primary key,
  seen timestamptz not null default now()
);
create table if not exists public.remote_state (
  computer text not null,
  part text not null,
  value jsonb not null,
  changed timestamptz not null default now(),
  primary key (computer, part)
);
create table if not exists public.remote_commands (
  id uuid primary key,
  computer text not null,
  phone uuid not null references public.remote_phones(id) on delete cascade,
  action text not null,
  args jsonb not null default '{}'::jsonb,
  sent timestamptz not null default now(),
  state text not null default 'waiting',
  answer text,
  picture text,
  ended timestamptz
);
create index if not exists remote_commands_waiting on public.remote_commands (computer, state);

-- Only the computers' secret key reads the tables themselves.
alter table public.remote_pairs enable row level security;
alter table public.remote_phones enable row level security;
alter table public.remote_computers enable row level security;
alter table public.remote_state enable row level security;
alter table public.remote_commands enable row level security;
revoke all on public.remote_pairs, public.remote_phones, public.remote_computers, public.remote_state, public.remote_commands
  from public, anon, authenticated;
grant usage on schema public to service_role, anon;
grant select, insert, update, delete on public.remote_pairs, public.remote_phones, public.remote_computers, public.remote_state, public.remote_commands
  to service_role;

create or replace function public.remote_hash(t text) returns text
language sql immutable set search_path = '' as $$
  select encode(sha256(convert_to(t, 'UTF8')), 'hex')
$$;

-- The phone with this token, or an error.
create or replace function public.remote_phone(p_token text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare v uuid;
begin
  update public.remote_phones set seen = now() where token_hash = public.remote_hash(p_token) returning id into v;
  if v is null then
    raise exception 'not paired' using errcode = 'PT401';
  end if;
  return v;
end $$;

-- A pairing code (made by a Scheduler, good once, for 10 minutes) for a token.
create or replace function public.remote_pair(p_code text, p_name text) returns text
language plpgsql security definer set search_path = '' as $$
declare t text; n int;
begin
  delete from public.remote_pairs where made < now() - interval '10 minutes';
  delete from public.remote_pairs where code_hash = public.remote_hash(upper(regexp_replace(p_code, '[^A-Za-z0-9]', '', 'g')));
  get diagnostics n = row_count;
  if n = 0 then
    raise exception 'wrong or expired code' using errcode = 'PT403';
  end if;
  t := replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
  insert into public.remote_phones (name, token_hash) values (left(coalesce(nullif(trim(p_name), ''), 'phone'), 60), public.remote_hash(t));
  return t;
end $$;

-- Every computer, and the parts changed since p_since (null: all). Overlaps by 10 s so none is missed.
create or replace function public.remote_read(p_token text, p_since timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
  perform public.remote_phone(p_token);
  return jsonb_build_object(
    'now', now(),
    'computers', coalesce((select jsonb_agg(jsonb_build_object('computer', c.computer, 'seen', c.seen,
        'ago', floor(extract(epoch from now() - c.seen))::int) order by c.computer) from public.remote_computers c), '[]'::jsonb),
    'parts', coalesce((select jsonb_agg(jsonb_build_object('computer', s.computer, 'part', s.part, 'value', s.value))
        from public.remote_state s where p_since is null or s.changed > p_since - interval '10 seconds'), '[]'::jsonb));
end $$;

-- p_id is made by the phone, so a send tried twice is one command.
create or replace function public.remote_send(p_token text, p_id uuid, p_computer text, p_action text, p_args jsonb default '{}'::jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare v uuid;
begin
  v := public.remote_phone(p_token);
  insert into public.remote_commands (id, computer, phone, action, args)
    values (p_id, p_computer, v, p_action, coalesce(p_args, '{}'::jsonb)) on conflict (id) do nothing;
end $$;

-- How a command of this phone went. A command no computer took within 2 minutes is expired and never runs.
create or replace function public.remote_result(p_token text, p_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare v uuid; r jsonb;
begin
  v := public.remote_phone(p_token);
  update public.remote_commands set state = 'expired', ended = now()
    where id = p_id and state = 'waiting' and sent < now() - interval '2 minutes';
  select jsonb_build_object('state', c.state, 'answer', c.answer, 'picture', c.picture) into r
    from public.remote_commands c where c.id = p_id and c.phone = v;
  return r;
end $$;

create or replace function public.remote_unpair(p_token text) returns void
language plpgsql security definer set search_path = '' as $$
declare v uuid;
begin
  v := public.remote_phone(p_token);
  delete from public.remote_phones where id = v;
end $$;

-- A Scheduler's heartbeat: marks it online, takes its waiting commands, and says if a phone is looking.
create or replace function public.remote_beat(p_computer text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare cmds jsonb;
begin
  insert into public.remote_computers (computer) values (p_computer) on conflict (computer) do update set seen = now();
  delete from public.remote_commands where sent < now() - interval '1 day';
  with taken as (
    update public.remote_commands set state = 'taken'
      where computer = p_computer and state = 'waiting' and sent >= now() - interval '2 minutes'
      returning id, action, args, sent)
  select coalesce(jsonb_agg(jsonb_build_object('id', id, 'action', action, 'args', args) order by sent), '[]'::jsonb) into cmds from taken;
  return jsonb_build_object('commands', cmds,
    'looking', exists (select 1 from public.remote_phones where seen > now() - interval '60 seconds'));
end $$;

-- Supabase lets anon call new functions by default: only the phone's own are left open.
revoke execute on function public.remote_hash(text), public.remote_phone(text), public.remote_beat(text) from public, anon, authenticated;
revoke execute on function public.remote_pair(text, text), public.remote_read(text, timestamptz), public.remote_send(text, uuid, text, text, jsonb),
  public.remote_result(text, uuid), public.remote_unpair(text) from public, authenticated;
grant execute on function public.remote_pair(text, text), public.remote_read(text, timestamptz), public.remote_send(text, uuid, text, text, jsonb),
  public.remote_result(text, uuid), public.remote_unpair(text) to anon;
grant execute on function public.remote_beat(text), public.remote_hash(text) to service_role;

notify pgrst, 'reload schema';
