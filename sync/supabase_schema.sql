-- Quern account sync schema (Supabase / PostgreSQL)
-- Run once in the Supabase SQL Editor of the Quern project.
-- Safe to run again: every statement is idempotent.
--
-- Data model: one row per (user, section). Sections are written independently so two TVs
-- editing different things (e.g. addons on one, watch progress on another) never overwrite
-- each other. Sections holding secrets (Debrid keys, server passwords, tokens) are encrypted
-- on the device with a key derived from the user's password before upload: the server only
-- ever stores ciphertext for them.

create table if not exists public.quern_sync_sections (
  user_id     uuid        not null references auth.users(id) on delete cascade,
  section     text        not null check (section ~ '^[a-z_]{1,32}$'),
  payload     text        not null check (length(payload) <= 2000000),  -- ~2 MB per section
  encrypted   boolean     not null default false,
  revision    bigint      not null default 1,
  updated_by  text        not null default '',                          -- random device id, not personal
  updated_at  timestamptz not null default now(),
  primary key (user_id, section)
);

alter table public.quern_sync_sections enable row level security;

-- Expose the table to the Data API for signed-in users only (projects created with
-- "Grant API access to new tables automatically" turned off need this explicitly).
revoke all on public.quern_sync_sections from anon;
grant select, insert, update, delete on public.quern_sync_sections to authenticated;

drop policy if exists "own sections: select" on public.quern_sync_sections;
drop policy if exists "own sections: insert" on public.quern_sync_sections;
drop policy if exists "own sections: update" on public.quern_sync_sections;
drop policy if exists "own sections: delete" on public.quern_sync_sections;

create policy "own sections: select" on public.quern_sync_sections
  for select using (auth.uid() = user_id);
create policy "own sections: insert" on public.quern_sync_sections
  for insert with check (auth.uid() = user_id);
create policy "own sections: update" on public.quern_sync_sections
  for update using (auth.uid() = user_id) with check (auth.uid() = user_id);
create policy "own sections: delete" on public.quern_sync_sections
  for delete using (auth.uid() = user_id);

-- Server-side revision counter and timestamp, so devices can't fake them.
create or replace function public.quern_touch_section()
returns trigger language plpgsql as $$
begin
  new.updated_at := now();
  if tg_op = 'UPDATE' then
    new.revision := old.revision + 1;
  else
    new.revision := 1;
  end if;
  return new;
end $$;

drop trigger if exists quern_touch_section on public.quern_sync_sections;
create trigger quern_touch_section
  before insert or update on public.quern_sync_sections
  for each row execute function public.quern_touch_section();

-- Lets a signed-in user delete their own account and all synced data from inside the app.
create or replace function public.quern_delete_my_account()
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from auth.users where id = auth.uid();
end $$;

revoke all on function public.quern_delete_my_account() from public, anon;
grant execute on function public.quern_delete_my_account() to authenticated;

-- Legacy table from the first sync version (one opaque payload per user). Kept so older
-- app versions keep working; current app versions read and write only quern_sync_sections.
create table if not exists public.quern_sync (
  user_id    uuid primary key references auth.users(id) on delete cascade,
  payload    text not null,
  updated_at timestamptz not null default now()
);
alter table public.quern_sync enable row level security;
revoke all on public.quern_sync from anon;
grant select, insert, update on public.quern_sync to authenticated;
drop policy if exists "Users can read own sync state" on public.quern_sync;
drop policy if exists "Users can upsert own sync state" on public.quern_sync;
drop policy if exists "Users can update own sync state" on public.quern_sync;
create policy "Users can read own sync state" on public.quern_sync
  for select using (auth.uid() = user_id);
create policy "Users can upsert own sync state" on public.quern_sync
  for insert with check (auth.uid() = user_id);
create policy "Users can update own sync state" on public.quern_sync
  for update using (auth.uid() = user_id);

-- ============================================================================
-- One-scan TV sign-in relay (PART 6E, protocol v2)
-- Short-lived, single-use mailbox for ECDH + HKDF-SHA256 + AES-256-GCM sealed
-- sign-in envelopes so a signed-in phone can approve a TV on any network
-- (including mobile data). The server only ever sees ciphertext.
-- ============================================================================
create table if not exists public.quern_device_links (
  session_id    text        primary key check (length(session_id) between 16 and 64),
  tv_public_key text        not null check (length(tv_public_key) between 32 and 512),
  tv_name       text        not null check (length(tv_name) between 1 and 80),
  created_at    timestamptz not null default now(),
  expires_at    timestamptz not null default (now() + interval '5 minutes'),
  envelope      text        null check (envelope is null or length(envelope) <= 16384),
  approved_by   uuid        null references auth.users(id) on delete set null,
  consumed      boolean     not null default false
);

create index if not exists quern_device_links_expires_at_idx
  on public.quern_device_links (expires_at);

alter table public.quern_device_links enable row level security;

-- Lock down direct table access: no one (anon or authenticated) can list or read rows directly.
-- Anon TVs may only INSERT a fresh, unapproved row expiring within 5 minutes (use Prefer: return=minimal).
revoke all on public.quern_device_links from public, anon, authenticated;
grant insert on public.quern_device_links to anon;

drop policy if exists "device links: anon insert" on public.quern_device_links;
create policy "device links: anon insert" on public.quern_device_links
  for insert to anon
  with check (
    envelope is null
    and approved_by is null
    and consumed = false
    and expires_at > now()
    and expires_at <= now() + interval '5 minutes'
  );

-- Internal cleanup helper called by the relay RPCs to remove expired rows.
create or replace function public.quern_link_cleanup()
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from public.quern_device_links
  where expires_at <= now();
end $$;

revoke all on function public.quern_link_cleanup() from public, anon, authenticated;

-- TV (anon): polls by exact session_id; returns the sealed envelope ONCE, clears it, and marks consumed.
create or replace function public.quern_link_poll(p_session text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
  v_row public.quern_device_links%rowtype;
begin
  perform public.quern_link_cleanup();

  if p_session is null or length(p_session) < 16 or length(p_session) > 64 then
    return jsonb_build_object('status', 'expired');
  end if;

  select * into v_row
  from public.quern_device_links
  where session_id = p_session
  for update;

  if not found then
    return jsonb_build_object('status', 'expired');
  end if;

  if v_row.expires_at <= now() then
    delete from public.quern_device_links where session_id = p_session;
    return jsonb_build_object('status', 'expired');
  end if;

  if v_row.consumed then
    return jsonb_build_object('status', 'consumed');
  end if;

  if v_row.envelope is null then
    return jsonb_build_object('status', 'pending');
  end if;

  update public.quern_device_links
  set consumed = true,
      envelope = null
  where session_id = p_session;

  return jsonb_build_object('status', 'approved', 'envelope', v_row.envelope);
end $$;

revoke all on function public.quern_link_poll(text) from public, authenticated;
grant execute on function public.quern_link_poll(text) to anon;

-- TV (anon): deletes an unapproved, unconsumed session by exact session_id when closing/refreshing the QR.
create or replace function public.quern_link_cancel(p_session text)
returns void language plpgsql security definer set search_path = public as $$
begin
  perform public.quern_link_cleanup();

  if p_session is null or length(p_session) < 16 or length(p_session) > 64 then
    return;
  end if;

  delete from public.quern_device_links
  where session_id = p_session
    and consumed = false
    and approved_by is null;
end $$;

revoke all on function public.quern_link_cancel(text) from public, authenticated;
grant execute on function public.quern_link_cancel(text) to anon;

-- Phone (authenticated): writes the sealed envelope + approved_by = auth.uid() once on a live row.
create or replace function public.quern_link_approve(p_session text, p_envelope text)
returns text language plpgsql security definer set search_path = public as $$
declare
  v_row public.quern_device_links%rowtype;
begin
  perform public.quern_link_cleanup();

  if auth.uid() is null then
    return 'unauthorized';
  end if;

  if p_session is null or length(p_session) < 16 or length(p_session) > 64
     or p_envelope is null or length(p_envelope) = 0 or length(p_envelope) > 16384 then
    return 'invalid';
  end if;

  select * into v_row
  from public.quern_device_links
  where session_id = p_session
  for update;

  if not found then
    return 'expired';
  end if;

  if v_row.expires_at <= now() then
    delete from public.quern_device_links where session_id = p_session;
    return 'expired';
  end if;

  if v_row.consumed or v_row.approved_by is not null or v_row.envelope is not null then
    return 'already_used';
  end if;

  update public.quern_device_links
  set envelope = p_envelope,
      approved_by = auth.uid()
  where session_id = p_session;

  return 'approved';
end $$;

revoke all on function public.quern_link_approve(text, text) from public, anon;
grant execute on function public.quern_link_approve(text, text) to authenticated;

-- Phone (authenticated): polls whether the TV has consumed the row this user approved.
create or replace function public.quern_link_status(p_session text)
returns text language plpgsql security definer set search_path = public as $$
declare
  v_consumed boolean;
  v_expires  timestamptz;
begin
  perform public.quern_link_cleanup();

  if auth.uid() is null then
    return 'unauthorized';
  end if;

  if p_session is null or length(p_session) < 16 or length(p_session) > 64 then
    return 'expired';
  end if;

  select consumed, expires_at into v_consumed, v_expires
  from public.quern_device_links
  where session_id = p_session
    and approved_by = auth.uid();

  if not found then
    return 'expired';
  end if;

  if v_consumed then
    return 'consumed';
  end if;

  if v_expires <= now() then
    return 'expired';
  end if;

  return 'pending';
end $$;

revoke all on function public.quern_link_status(text) from public, anon;
grant execute on function public.quern_link_status(text) to authenticated;
