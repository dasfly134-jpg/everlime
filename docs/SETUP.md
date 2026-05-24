# Сборка EverLime из исходников

## Требования

- Android Studio (Ladybug или новее)
- JDK 11+
- Node.js 18+ (для `proxy-backend`)
- Аккаунты: **Firebase**, **Supabase**, опционально **Resend**, **Metered.ca**

## 1. Клонирование и секреты

```bash
git clone https://github.com/dasfly134-jpg/everlime.git
cd everlime
cp gradle.properties.example gradle.properties
cp app/google-services.json.example app/google-services.json
```

Заполните `gradle.properties` своими значениями.  
Файлы **`gradle.properties`**, **`app/google-services.json`**, **`proxy-backend/.env`** не должны попадать в git.

Проверка перед пушем:

```bash
# Windows PowerShell
.\scripts\check-secrets.ps1
```

## 2. Firebase

1. Создайте проект в [Firebase Console](https://console.firebase.google.com/).
2. Включите **Realtime Database** и **Authentication** (Email/Password при необходимости).
3. Скачайте `google-services.json` для пакета `everlimetests.ru` → положите в `app/`.
4. Скопируйте URL базы в `FIREBASE_DB_URL` в `gradle.properties`.
5. Загрузите `database.rules.json` в Rules RTDB (отредактируйте под свою модель при необходимости).
6. **Service account** JSON — только на VPS в `proxy-backend/` (не в репозиторий).

## 3. Supabase

1. Создайте проект на [supabase.com](https://supabase.com).
2. Выполните миграцию `supabase/migrations/20260516000000_create_fcm_tokens.sql`.
3. Задеплойте Edge Function `supabase/functions/push-message` с секретами:
   - `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`
   - `FIREBASE_PROJECT_ID`, `FIREBASE_CLIENT_EMAIL`, `FIREBASE_PRIVATE_KEY`
4. Anon key → `SUPABASE_ANON_KEY` в `gradle.properties`.
5. Service role → только в `.env` прокси и в секретах Edge Function.

## 4. Proxy backend (VPS)

```bash
cd proxy-backend
cp .env.example .env
# заполните .env
npm install
node index.js
# или: pm2 start index.js --name everlime-proxy
```

`API_SECRET` в `.env` = `PROXY_API_SECRET` в `gradle.properties`.

Подробнее: [docs/DEPLOY_PROXY.md](DEPLOY_PROXY.md).

## 5. Сборка APK

```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

## 6. Звонки и пуши

| Функция | Нужно |
|--------|--------|
| Звонки WebRTC | `METERED_TURN_USER` / `METERED_TURN_CREDENTIAL` |
| Пуши в фоне | Supabase `fcm_tokens` + Edge `push-message` + прокси `/fcm/register` |
| Email-коды | `RESEND_API_KEY` |

## Лицензия

См. [LICENSE](../LICENSE) в корне репозитория.
