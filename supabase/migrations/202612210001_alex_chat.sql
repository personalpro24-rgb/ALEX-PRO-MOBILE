begin;
create table if not exists public.alex_chat_limits (
  singleton boolean primary key default true check(singleton),
  user_minute int not null default 10 check(user_minute>0),
  user_day int not null default 100 check(user_day>0),
  global_minute int not null default 20 check(global_minute>0),
  global_day int not null default 500 check(global_day>0),
  global_daily_reserved_tokens bigint not null default 2000000 check(global_daily_reserved_tokens>0),
  user_daily_reserved_tokens bigint not null default 200000 check(user_daily_reserved_tokens>0)
);
insert into public.alex_chat_limits(singleton) values(true) on conflict do nothing;
create table if not exists public.alex_chat_requests (
  id uuid primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  thread_id uuid not null,
  created_at timestamptz not null default clock_timestamp(),
  reserved_tokens int not null check(reserved_tokens between 1 and 32768),
  status text not null default 'running' check(status in ('running','done','failed'))
);
create index if not exists alex_requests_time on public.alex_chat_requests(created_at);
create index if not exists alex_requests_user_time on public.alex_chat_requests(user_id,created_at);
create table if not exists public.alex_chat_turns (
  request_id uuid primary key references public.alex_chat_requests(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  thread_id uuid not null,
  created_at timestamptz not null default clock_timestamp(),
  prompt text not null check(octet_length(prompt)<=12000),
  answer text not null check(octet_length(answer)<=65536),
  model text not null
);
create index if not exists alex_turns_context on public.alex_chat_turns(user_id,thread_id,created_at desc);
create table if not exists public.alex_chat_memory (
  user_id uuid primary key references auth.users(id) on delete cascade,
  memory text not null check(octet_length(memory)<=4000)
);
alter table public.alex_chat_limits enable row level security;
alter table public.alex_chat_requests enable row level security;
alter table public.alex_chat_turns enable row level security;
alter table public.alex_chat_memory enable row level security;
revoke all on public.alex_chat_limits,public.alex_chat_requests,public.alex_chat_turns,public.alex_chat_memory from public,anon,authenticated;
grant select,insert,update,delete on public.alex_chat_limits,public.alex_chat_requests,public.alex_chat_turns,public.alex_chat_memory to service_role;
-- Single locked configuration row serializes check-and-reserve across all workers.
-- Failed and abandoned requests remain charged; an expired lease cannot be finalized.
create or replace function public.alex_chat_reserve(p_user uuid,p_thread uuid,p_id uuid,p_tokens int)
returns text language plpgsql security invoker set search_path = '' as $$
declare lim public.alex_chat_limits%rowtype; t timestamptz; day_start timestamptz; umin bigint; uday bigint; gmin bigint; gday bigint; utok bigint; gtok bigint;
begin
  select * into strict lim from public.alex_chat_limits where singleton for update;
  t := clock_timestamp();
  day_start := date_trunc('day',t at time zone 'UTC') at time zone 'UTC';
  if p_tokens not between 1 and 32768 then return 'invalid'; end if;
  if exists(select 1 from public.alex_chat_requests where user_id=p_user and status='running' and created_at>t-interval '180 seconds') then return 'busy'; end if;
  select count(*) filter(where created_at>t-interval '1 minute'),count(*) filter(where created_at>=day_start),coalesce(sum(reserved_tokens) filter(where created_at>=day_start),0)
    into gmin,gday,gtok from public.alex_chat_requests where created_at>=least(day_start,t-interval '1 minute');
  select count(*) filter(where created_at>t-interval '1 minute'),count(*) filter(where created_at>=day_start),coalesce(sum(reserved_tokens) filter(where created_at>=day_start),0)
    into umin,uday,utok from public.alex_chat_requests where user_id=p_user and created_at>=least(day_start,t-interval '1 minute');
  if gmin>=lim.global_minute or gday>=lim.global_day or gtok+p_tokens>lim.global_daily_reserved_tokens then return 'global_limit'; end if;
  if umin>=lim.user_minute or uday>=lim.user_day or utok+p_tokens>lim.user_daily_reserved_tokens then return 'user_limit'; end if;
  insert into public.alex_chat_requests(id,user_id,thread_id,reserved_tokens) values(p_id,p_user,p_thread,p_tokens);
  return 'ok';
end $$;
create or replace function public.alex_chat_finish(p_user uuid,p_id uuid,p_prompt text,p_answer text,p_model text,p_ok boolean)
returns boolean language plpgsql security invoker set search_path = '' as $$
declare r public.alex_chat_requests%rowtype;
begin
  update public.alex_chat_requests set status=case when p_ok then 'done' else 'failed' end
  where id=p_id and user_id=p_user and status='running' and created_at>clock_timestamp()-interval '180 seconds' returning * into r;
  if not found then return false; end if;
  if p_ok then
    insert into public.alex_chat_turns(request_id,user_id,thread_id,prompt,answer,model)
      values(r.id,r.user_id,r.thread_id,p_prompt,p_answer,p_model);
  end if;
  return true;
end $$;
revoke all on function public.alex_chat_reserve(uuid,uuid,uuid,int), public.alex_chat_finish(uuid,uuid,text,text,text,boolean) from public,anon,authenticated;
grant execute on function public.alex_chat_reserve(uuid,uuid,uuid,int), public.alex_chat_finish(uuid,uuid,text,text,text,boolean) to service_role;
commit;
