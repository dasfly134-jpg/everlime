# Как выложить EverLime на GitHub вручную (пошагово)

Модель как у **Telegram**: исходный код открыт, **серверы и ключи — только у вас**.  
Пользователи либо качают **ваш готовый APK**, либо собирают сами, но тогда им нужна **ваша конфигурация** (не из git).

---

## Схема: что где лежит

```
┌─────────────────────────────────────────────────────────────┐
│  GitHub (публично) — папка everlime-github                  │
│  • Код Android (app/)                                       │
│  • Код прокси (proxy-backend/) — без .env                   │
│  • Supabase миграции, database.rules.json                   │
│  • Только *.example (шаблоны ключей)                        │
│  • README, docs, LICENSE                                    │
└─────────────────────────────────────────────────────────────┘
                              │
                              │ APK с вашими URL/секретами
                              ▼
┌─────────────────────────────────────────────────────────────┐
│  GitHub Releases — app-release.apk (собираете ВЫ локально)    │
└─────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────────────────────────┐
│  Только у вас (НЕ в GitHub)                                   │
│  • VPS: proxy-backend/.env + serviceAccountKey.json         │
│  • gradle.properties (секреты для сборки APK)               │
│  • app/google-services.json                                 │
│  • Supabase service_role, Firebase private key              │
└─────────────────────────────────────────────────────────────┘
```

**Важно:** в открытом репозитории **нет** `PROXY_API_SECRET`, Resend, TURN, service role.  
Поэтому «склонировал и собрал» **без вашего конфига** — к **вашим** серверам не подключится. Это защита для вас.

Чтобы люди пользовались **именно вашим** мессенджером:

1. Выкладываете **исходники** на GitHub.
2. В **Releases** выкладываете **готовый APK**, собранный у себя с `gradle.properties`.

---

## Этап 1. Что положить на GitHub (файлы и папки)

Корень репозитория = содержимое `C:\everlimetests\everlime-github`.

| Выложить | Не выкладывать |
|----------|----------------|
| `app/src/` — весь код и ресурсы | `app/google-services.json` |
| `app/build.gradle.kts`, `app/proguard-rules.pro` | `gradle.properties` (с ключами) |
| `app/google-services.json.example` | `local.properties` |
| `gradle/`, `gradlew`, `gradlew.bat` | `app/build/`, `build/`, `.gradle/` |
| `build.gradle.kts`, `settings.gradle.kts` | `proxy-backend/.env`, `.env1` |
| `gradle.properties.example` | `**/serviceAccountKey.json` |
| `gradle.properties` — только **без секретов** (у вас уже так) | `proxy-backend/node_modules/` |
| `proxy-backend/index.js`, `package.json`, `.env.example` | APK, keystore (`.jks`) |
| `supabase/` | `.idea/` |
| `database.rules.json` | |
| `README.md`, `LICENSE`, `SECURITY.md`, `docs/` | |
| `scripts/check-secrets.ps1` | |
| `.gitignore` | |

Перед загрузкой:

```powershell
cd C:\everlimetests\everlime-github
.\scripts\check-secrets.ps1
```

Должно быть: `OK: no obvious secrets found.`

---

## Этап 2. Создать репозиторий на GitHub

1. Зайдите на [github.com](https://github.com) → **New repository**.
2. Имя репозитория: `everlime` (аккаунт **dasfly134-jpg**, не организация `everlime`).
3. **Public**.
4. Не ставьте галочки «Add README» / «Add .gitignore» — они уже есть в папке.
5. **Create repository**.

---

## Этап 3. Залить код вручную (через Git)

В PowerShell:

```powershell
cd C:\everlimetests\everlime-github

git status
# Не должно быть: gradle.properties с ключами, google-services.json, .env

git add .
git status

git commit -m "Open source: EverLime Android client and proxy"

git branch -M main
git remote add origin https://github.com/dasfly134-jpg/everlime.git
git push -u origin main
```

Если `git` не установлен — можно через **GitHub Desktop**: File → Add local repository → папка `everlime-github` → Publish repository.

---

## Этап 4. Что остаётся только у вас (серверы)

### На VPS (прокси)

Папка `proxy-backend` на сервере, файл **`.env`** (не в git):

- `FIREBASE_DB_URL` — ваша Firebase RTDB
- `GOOGLE_APPLICATION_CREDENTIALS` — путь к JSON админки Firebase
- `API_SECRET` — пароль для заголовка `X-Api-Secret`
- `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` — для медиа и FCM

Запуск: `npm install` → `node index.js` или `pm2`.

Подробно: [DEPLOY_PROXY.md](DEPLOY_PROXY.md).

### У себя на ПК (для сборки APK)

Файл **`gradle.properties`** (копия из `gradle.properties.example`, заполненный):

```properties
FIREBASE_DB_URL=https://ВАШ-проект-default-rtdb....
PROXY_BASE_URL=http://ВАШ_IP_ИЛИ_ДОМЕН:3000
PROXY_API_SECRET=тот_же_что_API_SECRET_в_.env
SUPABASE_URL=https://xxxx.supabase.co
SUPABASE_ANON_KEY=anon_ключ_из_Supabase
RESEND_API_KEY=...
METERED_TURN_USER=...
METERED_TURN_CREDENTIAL=...
```

Файл **`app/google-services.json`** — скачать из Firebase Console.

Эти два файла **никогда не коммитить**.

---

## Этап 5. Как пользователи пользуются ВАШИМ мессенджером

### Вариант A — для обычных людей (рекомендуется)

1. Вы собираете APK у себя (см. этап 6).
2. GitHub → репозиторий → **Releases** → **Create a new release**.
3. Прикрепляете `app-release.apk` или `app-debug.apk`.
4. В описании: «Официальная сборка EverLime, подключается к серверам проекта».

Пользователь скачивает APK с Releases — **ничего настраивать не нужно**.

### Вариант B — разработчик клонировал репозиторий

Он **не** увидит ваших секретов в git. Варианты:

- Собрать **свой** Firebase + VPS (свой мессенджер).
- Или вы отдельно (не в git) даёте файл `official-config.zip` с `gradle.properties` + `google-services.json` — только доверенным тестерам.

Публично в README пишите: «Официальный клиент — APK в Releases».

---

## Этап 6. Собрать официальный APK (у себя)

```powershell
cd C:\everlimetests
# или everlime-github, если там актуальный код

# Должны быть:
#   gradle.properties (с ключами)
#   app\google-services.json

.\gradlew.bat assembleDebug
```

APK:

`app\build\outputs\apk\debug\app-debug.apk`

Для магазина позже: `assembleRelease` + подпись keystore (keystore тоже не в git).

Этот APK залейте в **Releases**.

---

## Этап 7. Android Studio (для тех, кто откроет код)

1. Clone репозитория с GitHub.
2. Android Studio → **Open** → папка проекта (где `build.gradle.kts`).
3. Скопировать `gradle.properties.example` → `gradle.properties` и заполнить **или** использовать ваш APK из Releases.
4. Положить `google-services.json` в `app/`.
5. **Sync Project with Gradle Files** → Run.

Без шага 3–4 проект соберётся, но чаты/медиа к **вашим** серверам не подключатся.

---

## Безопасность для вас (как у крупных мессенджеров)

| Секрет | Где хранить | В GitHub? |
|--------|-------------|-----------|
| `API_SECRET` / `PROXY_API_SECRET` | VPS `.env` + локальный `gradle.properties` | Нет |
| Firebase Admin JSON | Только VPS | Нет |
| Supabase **service_role** | VPS `.env`, Edge Function secrets | Нет |
| Supabase **anon** | В APK (ограничен RLS) | Можно в gradle.properties при сборке, не в git |
| Resend, TURN, Stripe | Только локально / VPS | Нет |
| IP/домен прокси | README (публично) | Да, это не секрет |

Если ключ когда-то попал в git — **смените** его в консоли Firebase/Supabase/Resend и на VPS.

Проверка перед каждым push:

```powershell
.\scripts\check-secrets.ps1
```

---

## Краткий чеклист

- [ ] Код в `everlime-github`, проверен `check-secrets.ps1`
- [ ] Репозиторий на GitHub создан, `git push`
- [ ] На VPS работает `proxy-backend` с `.env`
- [ ] Firebase rules загружены, Supabase миграции применены
- [ ] APK собран локально с `gradle.properties`
- [ ] APK выложен в **Releases**
- [ ] В README указано: «Скачать APK → Releases»

---

## Частые вопросы

**Можно ли в git положить только URL прокси без секрета?**  
Да, URL можно указать в README. Без `PROXY_API_SECRET` приложение к прокси не подключится — секрет только в APK и в `.env` на VPS.

**Увидят ли люди мою базу пользователей?**  
Нет, если в git нет service account и service_role. В репозитории только клиентский код и anon key (с правилами Supabase/Firebase).

**Кто-то форкнул и поднял свой сервер?**  
Да, это нормально для open source — будет отдельная сеть. Ваша сеть — только с вашим APK и вашим VPS.
