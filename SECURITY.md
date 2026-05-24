# Безопасность

## Что нельзя публиковать

- `config/private.properties` — Resend, TURN и прочие личные ключи
- `proxy-backend/.env` и Firebase Admin JSON
- `SUPABASE_SERVICE_ROLE_KEY`, `FIREBASE_PRIVATE_KEY`, Stripe/YooKassa секреты
- Персональные данные пользователей, дампы баз, логи с токенами

## Что может быть в открытом репозитории (намеренно)

- `config/client.properties` — URL прокси, Supabase **anon**, `PROXY_API_SECRET` (клиентский ключ; тот же, что в собранном APK)
- `app/google-services.json` — стандартный Firebase Android config (ограничьте API key по package + SHA-1 в Google Cloud)

Это не даёт доступа к серверу администратора, только к **клиентскому** API, как у любого мессенджера с открытым исходником.

## Ротация ключей

Если ключ случайно попал в git:

1. Немедленно отзовите/перевыпустите ключ в соответствующей консоли.
2. Удалите секрет из истории git (`git filter-repo` / BFG) или создайте новый репозиторий.
3. Обновите `.env` на VPS и `gradle.properties` локально.

## Сообщить об уязвимости

Откройте issue в репозитории — не публикуйте эксплойты публично до исправления.
