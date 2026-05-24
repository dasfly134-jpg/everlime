# Деплой proxy-backend на VPS

## Подготовка

1. Установите Node.js 18+ и откройте порт `PORT` (по умолчанию 3000).
2. Скопируйте папку `proxy-backend` на сервер.
3. `cp .env.example .env` и заполните переменные.

## Обязательные переменные `.env`

| Переменная | Описание |
|------------|----------|
| `PORT` | Порт HTTP (например 3000) |
| `FIREBASE_DB_URL` | URL Realtime Database |
| `GOOGLE_APPLICATION_CREDENTIALS` | Абсолютный путь к JSON service account |
| `API_SECRET` | Случайная строка; то же значение → `PROXY_API_SECRET` в приложении |

## Supabase (медиа, FCM, косметика)

| Переменная | Описание |
|------------|----------|
| `SUPABASE_URL` | URL проекта |
| `SUPABASE_ANON_KEY` | Anon key (публичный) |
| `SUPABASE_SERVICE_ROLE_KEY` | **Только на сервере**, для `/fcm/register` и загрузок |

## Запуск

```bash
npm install
node index.js
```

С pm2:

```bash
pm2 start index.js --name everlime-proxy
pm2 save
```

## Проверка

```bash
curl -s http://127.0.0.1:3000/health
```

Регистрация FCM (подставьте свой секрет и тестовые id):

```bash
curl -X POST http://127.0.0.1:3000/fcm/register \
  -H "Content-Type: application/json" \
  -H "X-Api-Secret: YOUR_API_SECRET" \
  -d "{\"userId\":\"test-user\",\"token\":\"test-token\"}"
```

## Edge Function push-message

Секреты в Supabase Dashboard → Edge Functions → `push-message`:

- `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`
- `FIREBASE_PROJECT_ID`, `FIREBASE_CLIENT_EMAIL`, `FIREBASE_PRIVATE_KEY`

Не храните `FIREBASE_PRIVATE_KEY` в git.
