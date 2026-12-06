# Особиста бухгалтерія

Курсовий проєкт з дисципліни «Технології розроблення програмного забезпечення».
Тема 27 — «Особиста бухгалтерія». Патерни: **State, Prototype, Decorator, Bridge, Flyweight**, архітектура **SOA**.

Десктопна програма на JavaFX для обліку доходів і витрат: рахунки в різних валютах, заплановані й проведені операції, періодичні платежі, розподіл витрат за категоріями, спільний облік для родини, звіти, імпорт та експорт Excel і CSV, розпізнавання чеків.

## Архітектура

```
Desktop (JavaFX) ──HTTP──► gateway :8080 ──► accounts :8081 ──► PostgreSQL ledger   :55432
                                         ├─► reports  :8082
                                         ├─► exchange :8083 ──► PostgreSQL exchange :55433
                                         └─► receipts :8084 (tesseract, pdftoppm)
```

| Модуль | Порт | Призначення |
|---|---|---|
| `gateway` | 8080 | Єдина точка входу: `/api/{service}/**` пересилає запит потрібному сервісу і перевіряє токен |
| `accounts` | 8081 | Користувачі, рахунки, операції, планування, категорії, бюджети, родина. Єдиний власник бази `ledger` |
| `reports` | 8082 | Звіти у форматі тексту, CSV і XLSX |
| `exchange` | 8083 | Імпорт та експорт Excel і CSV, обмін із зовнішньою PostgreSQL |
| `receipts` | 8084 | Розпізнавання чеків (зображення і PDF), мови `ukr+eng` |
| `desktop` | — | Клієнт JavaFX |

Кожен сервіс віддає OpenAPI-опис свого REST API за адресою `/v3/api-docs` (springdoc). Swagger UI не підключено.

### Де які патерни

| Патерн | Де в коді |
|---|---|
| State | `accounts/.../Operations.java` — `enum State` (PLANNED → POSTED → CANCELLED); `Planning.java` — стан правила (ACTIVE, FINISHED, CANCELLED) |
| Prototype | `accounts/.../Planning.java` — `Template.copy()`, `occurrence()`, `copyFor()` |
| Decorator | `exchange/.../Exchange.java` — `Check`, `AmountCheck`, `UniqueCheck` |
| Bridge | `reports/.../Reports.java` — `Report` (детальний, підсумковий) × `Format` (текст, CSV, XLSX) |
| Flyweight | `accounts/.../CurrencyRegistry.java` — пул об'єктів валют |

## Що потрібно встановити

- **JDK 25.** Змінна середовища `JAVA_HOME` має вказувати на нього.
- **Maven 3.9+**, команда `mvn` має бути в `PATH`.
- **Windows PowerShell.** Скрипт запуску написано під Windows.
- Для баз даних і розпізнавання чеків — **один із двох варіантів**:
  - **Docker Desktop** (варіант А), або
  - **PostgreSQL 17** (папка `bin` з `initdb`, `pg_ctl`), **Tesseract** з мовними даними `ukr` і `eng`, **Poppler** (`pdftoppm`) (варіант Б).

## Запуск

Усе запускає один скрипт [`run.ps1`](run.ps1). Він:
1. збирає проєкт (`mvn package`, разом із тестами);
2. запускає бази даних;
3. запускає сервіси;
4. чекає, поки вони відповідатимуть на `/health`;
5. відкриває десктопну програму.

**Коли закриєш вікно програми, скрипт сам зупинить сервіси й бази.**

### Варіант А — через Docker

Запусти Docker Desktop, потім у корені репозиторію:

```powershell
$env:JAVA_HOME = 'C:\шлях\до\jdk-25'
.\run.ps1
```

Docker Compose ([`compose.yaml`](compose.yaml)) підніме обидві бази PostgreSQL і контейнер із сервісом `receipts` (Tesseract і Poppler уже всередині). Решта сервісів запускаються як звичайні Java-процеси. Під час першого запуску Docker завантажує образи, тож потрібен інтернет.

Дані зберігаються в томах Docker `ledger-data` і `exchange-data`.

### Варіант Б — без Docker, на локальних програмах

```powershell
$env:JAVA_HOME = 'C:\шлях\до\jdk-25'
.\run.ps1 -PostgresBin 'C:\шлях\до\pgsql\bin' -OcrBin 'C:\шлях\до\ocr\bin' -Tessdata 'C:\шлях\до\tessdata'
```

| Параметр | Що вказати |
|---|---|
| `-PostgresBin` | папку `bin` PostgreSQL 17 (`initdb.exe`, `pg_ctl.exe`) |
| `-OcrBin` | папку, де лежать `tesseract.exe` і `pdftoppm.exe` |
| `-Tessdata` | папку з мовними файлами `ukr.traineddata` і `eng.traineddata` |
| `-DataRoot` | *(необов'язково)* де зберігати бази, за замовчуванням `.local` |
| `-BackupBin` | *(необов'язково)* папку з `pg_dump.exe` для щоденних резервних копій. Якщо `pg_dump.exe` є в `-PostgresBin`, береться звідти |

Під час першого запуску скрипт сам створює бази в `.local\ledger` і `.local\exchange` з випадковими паролями. Паролі зберігаються у файлах `.local\ledger.key` і `.local\exchange.key`. Папка `.local` до репозиторію не потрапляє.

### Перший вхід

У вікні «Вхід до особистої бухгалтерії» введи електронну адресу й пароль (від 10 символів) і натисни **«Зареєструватися»**. Реєстрація без коду запрошення створює нове домогосподарство, і ти стаєш його власником. Інших учасників можна запросити кодом, який створюється на вкладці «Профіль».

### Як перевірити, що все працює

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/ledger/health
```

Опис API (наприклад, сервісу звітів): `http://127.0.0.1:8082/v3/api-docs`.

## Тести і покриття

```powershell
mvn test
```

26 тестів JUnit 5 у модулях `accounts`, `reports` і `exchange`:

| Клас | Що перевіряє |
|---|---|
| `FinanceTest` | точність сум, депозити й кредити, переходи стану операцій (State), ідентифікатори й дати операцій з правил |
| `PatternsTest` | Prototype, Flyweight, причина помилки планувальника, перевірка неповних операцій |
| `ImportValidationTest` | Decorator: перевірки рядків під час імпорту |
| `ReportBridgeTest` | Bridge: усі поєднання звітів і форматів |

Звіт про покриття JaCoCo створюється під час `mvn package` у `<модуль>/target/site/jacoco/index.html`.

## Резервні копії та службові скрипти

Ці скрипти стосуються лише варіанта Б, тобто бази в `.local`.

| Скрипт | Призначення |
|---|---|
| `data-copy.ps1 -Action Backup -Archive D:\копія.zip` | архів папки `.local`, коли програма **зупинена** |
| `data-copy.ps1 -Action Restore -Archive D:\копія.zip -DataRoot <нова папка>` | відновлення з такого архіву в нову папку |
| `live-copy.ps1` | знімок `pg_dump` працюючих баз. Під час роботи `run.ps1` знімок робиться автоматично раз на день у `.backups\<дата>` |
| `claim-legacy.ps1 -OwnerEmail <пошта>` | одноразово передає рахунки зі старої версії бази (без власників) вказаному власнику домогосподарства |

## Якщо щось не запускається

| Повідомлення | Що зробити |
|---|---|
| `Set JAVA_HOME to JDK 25 before starting.` | задати `$env:JAVA_HOME` перед запуском |
| `Maven build failed.` | подивитися вивід Maven вище: найчастіше це не той JDK або тест, що не пройшов |
| `Docker Compose failed.` | запустити Docker Desktop або скористатися варіантом Б |
| `Set OcrBin to a folder containing tesseract and pdftoppm.` | правильно вказати `-OcrBin` |
| `Cannot start ledger on 55432` | порт зайнятий іншим PostgreSQL або попередній запуск не завершився; див. `.local\ledger.log` |
| `A service stopped.` / `Startup timed out.` | подивитися `<модуль>\target\service.log` і `service-error.log` |

## Структура репозиторію

```
accounts/   gateway/   reports/   exchange/   receipts/   desktop/   — модулі Maven
tools/ClaimLegacy.java                                         — перенесення старих даних
run.ps1, compose.yaml                                          — запуск
data-copy.ps1, live-copy.ps1, claim-legacy.ps1                 — дані та резервні копії
pom.xml                                                        — батьківський POM (Spring Boot 3.5, Java 25, JaCoCo)
```
