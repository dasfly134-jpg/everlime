-- Токены FCM для пушей (сообщения и звонки). Используются Edge Function push-message и прокси /fcm/register.

create table if not exists public.fcm_tokens (
  user_id text not null,
  token text not null,
  updated_at timestamptz not null default now(),
  primary key (user_id, token)
);

create index if not exists fcm_tokens_user_id_idx on public.fcm_tokens (user_id);

alter table public.fcm_tokens enable row level security;

-- Прямая запись с телефона через anon обычно не нужна (идёт через прокси + service_role).
-- При необходимости можно добавить политику для authenticated users.
