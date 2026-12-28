begin;
create or replace function public.alex_chat_recover(p_request uuid, p_thread uuid)
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare caller uuid := auth.uid(); saved_answer text; saved_model text; req_status text;
begin
  if caller is null or p_request is null or p_thread is null then raise insufficient_privilege using message = 'Authentication required'; end if;
  select t.answer,t.model into saved_answer,saved_model from public.alex_chat_turns t where t.user_id=caller and t.thread_id=p_thread and t.request_id=p_request limit 1;
  if found then return pg_catalog.jsonb_build_object('state','done','answer',saved_answer,'model',saved_model,'done',true); end if;
  select r.status into req_status from public.alex_chat_requests r where r.user_id=caller and r.thread_id=p_thread and r.id=p_request limit 1;
  return pg_catalog.jsonb_build_object('state',case when req_status='running' then 'pending' when req_status='failed' then 'failed' when req_status is null then 'missing' else 'closed' end);
end; $$;
revoke all on function public.alex_chat_recover(uuid,uuid) from public, anon, authenticated;
grant execute on function public.alex_chat_recover(uuid,uuid) to authenticated;
notify pgrst, 'reload schema';
commit;
