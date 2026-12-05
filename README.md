# teza-backend

Backend публичной базы аргументов teza: Java 21, Spring Boot, PostgreSQL.
Текущий API поддерживает вход редактора, создание, просмотр и изменение вопросов.
У вопроса можно создать закрытый разбор: `POST /api/v1/questions/{id}/analyses`,
получить список (без текста) и открыть свой разбор по его ID. Сохраняются
название, подготовленный текст, тип материала и сведения о подготовке.
Принятый текст версии 1 доступен 30 дней, затем очищается; граф и LLM пока
не реализованы. Контракт и границы —
[CASE-01](https://github.com/PeregrinAl/teza/blob/codex/sdd-onboarding/docs/specs/004-analysis-drafts.md).

## Удалённый запуск без Docker

Backend можно запускать на отдельном ноутбуке с Manjaro: JRE 21,
PostgreSQL и служба systemd. Сборку и интеграционные тесты выполняет GitHub
Actions; основной компьютер открывает приложение через SSH-туннель.
Docker на обоих компьютерах для такого запуска не нужен.
[Инструкция](https://github.com/PeregrinAl/teza/blob/codex/sdd-onboarding/docs/REMOTE-DEVELOPMENT.md).

После успешной проверки CI сохраняет `app.jar`, SHA-256 и commit SHA
в артефакт на 7 дней. Перед установкой должны пройти обе проверки CI
с PostgreSQL 16 и 18. Шаблоны службы, окружения и установщик — в `deploy/native`.
Это подготовка стенда; сам факт наличия файлов не подтверждает удалённый запуск.

## Запуск через Docker

Для публичного VPS совместная конфигурация web/backend/PostgreSQL18 и HTTPS
находится в [teza/deploy/vps](https://github.com/PeregrinAl/teza/tree/codex/sdd-onboarding/deploy/vps).
После тестов CI сохраняет готовый образ `teza-backend-image-<commit>`
с commit SHA и контрольной суммой; сборка приложения на VPS не требуется.
Следующие команды предназначены для локального запуска backend.

Нужен Docker с Compose v2: Docker Desktop на Windows/macOS или Docker Engine
с Compose на Linux. Команды выполняются в каталоге `teza-backend`.

**Windows — PowerShell:**

```powershell
Copy-Item .env.example .env
```

**macOS и Linux:**

```bash
cp .env.example .env
```

До первого запуска задайте в `.env` свои `POSTGRES_PASSWORD` и `EDITOR_PASSWORD`.
Пароль редактора — минимум 12 символов, максимум 72 байта UTF-8;
проще использовать 12–72 ASCII-символа: латиницу, цифры и знаки.
`EDITOR_USERNAME` — имя редактора. Значения записывайте без кавычек.
Не добавляйте `.env` в Git.

**Windows, macOS и Linux:**

```text
docker compose up -d --build
docker compose logs -f backend
```

Проверка готовности:

| Система | Команда |
| --- | --- |
| Windows, PowerShell | `Invoke-RestMethod http://localhost:8080/actuator/health` |
| macOS / Linux | `curl http://localhost:8080/actuator/health` |

Ожидаемый статус — `UP`. PostgreSQL и API доступны только с локальной машины.
Порт API меняется через `SERVER_PORT`, порт PostgreSQL — через `POSTGRES_PORT`.

Остановка на любой системе:

```text
docker compose down
```

Данные PostgreSQL сохраняются в Docker volume. Удаление volume удаляет и данные.

## Запуск без контейнера backend

Дополнительно нужен JDK 21; Maven загружает wrapper. Подготовьте `.env`, как выше,
запустите только PostgreSQL:

```text
docker compose up -d db
```

**Windows — PowerShell:**

```powershell
.\mvnw.cmd spring-boot:run
```

**macOS и Linux:**

```bash
./mvnw spring-boot:run
```

Приложение читает `.env` из текущего каталога. Если backend уже запущен в Docker,
сначала остановите его командой `docker compose stop backend`.

## API

Базовый адрес — `http://localhost:8080`. Рабочие вопросы доступны редактору;
публикация разборов появится в следующих версиях.

Для работы в браузере откройте `http://localhost:8080/login` и войдите
с `EDITOR_USERNAME` и `EDITOR_PASSWORD` из `.env`. После входа откроется
Swagger UI. Выполните `GET /api/v1/auth/csrf`, скопируйте значение `token`
и вставьте его в **Authorize → csrfToken**. Cookie сессии браузер передаёт сам;
после этого доступны и изменяющие запросы.

| Метод и путь | Назначение |
| --- | --- |
| `GET /api/v1/auth/csrf` | Получить CSRF-токен и имя заголовка; сохранить cookie сессии. |
| `POST /api/v1/auth/login` | Войти: form-поля `username`, `password` и CSRF-заголовок. |
| `GET /api/v1/auth/me` | Текущий редактор. |
| `POST /api/v1/auth/logout` | Завершить сессию; нужен CSRF-токен. |
| `GET /api/v1/questions?page=0&size=20` | Список вопросов. |
| `POST /api/v1/questions` | Создать вопрос. |
| `GET /api/v1/questions/{id}` | Получить вопрос. |
| `PATCH /api/v1/questions/{id}` | Изменить вопрос. |

После входа получите свежий CSRF-токен тем же запросом. Для всех изменяющих
запросов передавайте токен и cookie сессии; пароль повторно не нужен.
Подойдут Postman, HTTP-клиент IDE или другой клиент с сохранением cookies.

Тело создания вопроса:

```json
{
  "title": "Как проверить причинную связь?",
  "description": "Вопрос для учебного разбора",
  "type": "causal"
}
```

Типы: `empirical`, `causal`, `normative`, `predictive`, `practical`.
Для изменения передайте `version` из последнего `GET` и изменяемые поля:

```json
{
  "version": 0,
  "title": "Какие данные нужны для проверки причинной связи?"
}
```

Конфликт изменений возвращает `409`. Документация после входа:
`/swagger-ui/index.html`, схема — `/v3/api-docs`.

## Проверки

Нужны JDK 21 и работающий Docker. Тесты сами запускают отдельный PostgreSQL.

**Windows — PowerShell:**

```powershell
.\mvnw.cmd verify
```

**macOS и Linux:**

```bash
./mvnw verify
```

## SDD и LLM API

Разработка следует [порядку SDD](https://github.com/PeregrinAl/teza/blob/main/docs/DEVELOPMENT.md):
спецификация и критерии приёмки → план → реализация → проверки.
Коммиты оформляются как `type: description`, например `feat: add analysis jobs`.

LLM-интеграция и демонстрационный mock пока не реализованы. В `.env.example`
есть закомментированный проект настроек провайдера, URL API, модели, ключа
и лимитов. Эти переменные пока не читаются приложением и не передаются Compose;
их заполнение не включает AI. [Контракт LLM](https://github.com/PeregrinAl/teza/blob/main/docs/LLM-CONFIGURATION.md)
описывает будущую привязку и критерии проверки. Провайдер и модель выбираются
перед реализацией адаптера; настоящий ключ не добавляется в Git.

Спецификация и архитектура: [teza](https://github.com/PeregrinAl/teza).
