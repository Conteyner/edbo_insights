# Параметри запуску та конфігурація

Застосунок налаштовується через системні властивості Java у форматі:

```text
-Dназва.параметра=значення
```
У Maven параметри потрібно розміщувати **до** цілі `exec:java`:

```bash
mvn -Dedbo.generateReport=true exec:java -Dexec.mainClass=org.as.edbo.Main
```
В IntelliJ IDEA ці значення потрібно додавати до поля **VM options**

## Основні параметри

| Параметр | Тип | Початкове значення | Обов’язковий | Опис |
|---|---|---|---|---|
| `edbo.dataDir` | шлях | `edbo-data` | Ні | Основний каталог робочих даних. Від нього за замовчуванням визначаються шлях до SQLite-бази та каталогу HTML-звіту. Каталог створюється під час роботи за потреби. |
| `edbo.databaseName` | ім’я файла | `edbo.db` | Ні | Ім’я робочої SQLite-бази всередині `edbo.dataDir`. Це саме ім’я файла, а не повний шлях. Повний шлях формується як `<edbo.dataDir>/<edbo.databaseName>`. |
| `edbo.importManifest` | шлях | не задано | Для універсального імпорту | Шлях до JSON-маніфесту універсального імпортера. Маніфест визначає формат джерела, таблиці або Parquet-файли, `datasetId`, `snapshotDate` і зіставлення стовпців. Якщо параметр не задано, універсальний імпорт не запускається. |
| `edbo.importDryRun` | `true` / `false` | `false` | Ні | Якщо `true`, імортер перевіряє маніфест, джерело, стовпці, mappings, кількість рядків і capabilities, але не створює staging-базу та не замінює робочу базу. Працює лише разом з `edbo.importManifest`. |
| `edbo.generateReport` | `true` / `false` | `true` | Ні | Визначає, чи створювати HTML-звіт після імпорту та підготовки робочої бази. Якщо `false`, база оновлюється, але звіт не генерується. |
| `edbo.openReport` | `true` / `false` | `true` | Ні | Визначає, чи намагатися автоматично відкрити `index.html` після генерації звіту. Якщо середовище не підтримує `Desktop.browse`, шлях до файла буде надрукований у консолі. Не впливає на саму генерацію. |
| `edbo.reportDirectory` | шлях | `report` | Ні | Каталог основного HTML-звіту. Відносний шлях визначається відносно `edbo.dataDir`. Абсолютний шлях використовується без змін. За замовчуванням звіт створюється в `edbo-data/report`. |
| `edbo.reportNames` | `initials`, `full`, `hidden` | `initials` | Ні | Режим відображення імен у звіті. `initials` показує прізвище та ініціали, `full` — повне вихідне ім’я, `hidden` — технічний підпис на зразок `Applicant #N`. |
| `edbo.githubExportDirectory` | шлях | не задано | Ні | Додатковий каталог для статичного експорту, придатного для GitHub Pages. Генерується лише якщо ввімкнено `edbo.generateReport` і шлях відрізняється від основного `edbo.reportDirectory`. |
| `edbo.importLegacyJson` | `true` / `false` | `false` | Ні | Вмикає імпорт старих JSON-файлів із каталогу `<edbo.dataDir>/offers`. Це режим сумісності зі старим форматом і не стосується універсального manifest-імпорту. |
| `edbo.parquetOffers` | шлях | не задано | Лише для старого прямого Parquet-імпорту | Шлях до Parquet-файла конкурсних пропозицій у старому режимі імпорту без маніфесту. Повинен використовуватися разом з `edbo.parquetApplications`. |
| `edbo.parquetApplications` | шлях | не задано | Лише для старого прямого Parquet-імпорту | Шлях до Parquet-файла заяв у старому режимі імпорту без маніфесту. Повинен використовуватися разом з `edbo.parquetOffers`. |

## Режими відображення імен

| Значення | Відображення | Рекомендоване використання |
|---|---|---|
| `initials` | Прізвище та ініціали, наприклад `Іваненко І. П.` | Локальна аналітика зі зменшеним обсягом персональних даних. Це початковий режим. |
| `full` | Повне ім’я з вихідних даних | Лише локальний приватний звіт. Не використовуйте для публічного експорту. |
| `hidden` | Технічний підпис на зразок `Applicant #N` | Публічні скриншоти, демонстраційні звіти та статичний GitHub export. |

`edbo.reportNames=full` не поєднується з
`edbo.githubExportDirectory`. Із міркувань безпеки така конфігурація відхилена.

## Правила роботи зі шляхами

### `edbo.dataDir`

Може бути відносним або абсолютним шляхом:

```text
-Dedbo.dataDir=edbo-data
```

```text
-Dedbo.dataDir=C:\EDBO\data
```

### `edbo.databaseName`

Містить лише ім’я файла робочої бази:

```text
-Dedbo.databaseName=edbo.db
```

У поєднанні з:

```text
-Dedbo.dataDir=C:\EDBO\data
```

буде використано:

```text
C:\EDBO\data\edbo.db
```

### `edbo.reportDirectory`

Відносний шлях додається до `edbo.dataDir`.

Наприклад:

```text
-Dedbo.dataDir=C:\EDBO\data
-Dedbo.reportDirectory=report
```

створює звіт у:

```text
C:\EDBO\data\report
```

Абсолютний шлях використовується без додавання `edbo.dataDir`:

```text
-Dedbo.reportDirectory=D:\Reports\edbo-2026
```

### Необов’язкові шляхи

Порожнє значення для таких параметрів вважається відсутнім:

```text
edbo.importManifest
edbo.githubExportDirectory
edbo.parquetOffers
edbo.parquetApplications
```
## Рекомендовані конфігурації

### Перевірка manifest без імпорту

```text
-Dedbo.importManifest=C:\EDBO\import.json
-Dedbo.importDryRun=true
-Dedbo.generateReport=false
-Dedbo.openReport=false
```

Цей режим:

- перевіряє структуру маніфесту;
- відкриває SQLite або Parquet-джерело;
- розпізнає стовпці;
- показує mappings;
- рахує пропозиції та заяви;
- показує попередню карту capabilities;
- не змінює робочу базу.

Під час dry-run `dateTrends` попередньо має значення `false`. Остаточне
значення визначається після реального імпорту за кількістю збережених
коректних дат.

### Реальний імпорт і локальний звіт

```text
-Dedbo.importManifest=C:\EDBO\import.json
-Dedbo.importDryRun=false
-Dedbo.generateReport=true
-Dedbo.openReport=true
-Dedbo.reportNames=initials
```

### Імпорт без генерації звіту

```text
-Dedbo.importManifest=C:\EDBO\import.json
-Dedbo.importDryRun=false
-Dedbo.generateReport=false
-Dedbo.openReport=false
```

`edbo.openReport` у цьому випадку не має практичного ефекту, оскільки звіт
не створюється.

### Локальний звіт із повними іменами

```text
-Dedbo.generateReport=true
-Dedbo.openReport=true
-Dedbo.reportNames=full
```

Використовуйте лише для приватної локальної роботи.

### Публічний статичний експорт

```text
-Dedbo.importManifest=C:\EDBO\import.json
-Dedbo.importDryRun=false
-Dedbo.generateReport=true
-Dedbo.openReport=false
-Dedbo.reportNames=hidden
-Dedbo.githubExportDirectory=C:\GitHub\edbo-pages\report
```

При цьому спочатку створюється основний звіт у `edbo.reportDirectory`, а
потім окремий статичний звіт у `edbo.githubExportDirectory`.

### Генерація звіту з уже готової робочої бази

Не задавайте `edbo.importManifest`:

```text
-Dedbo.generateReport=true
-Dedbo.openReport=true
-Dedbo.reportNames=initials
```

Застосунок відкриє базу:

```text
<edbo.dataDir>/<edbo.databaseName>
```

оновить постійні ідентичності та сформує звіт.

### Старий прямий Parquet-імпорт

```text
-Dedbo.parquetOffers=C:\EDBO\offers.parquet
-Dedbo.parquetApplications=C:\EDBO\applications.parquet
-Dedbo.generateReport=true
-Dedbo.openReport=true
```

Обидва параметри є парними. Якщо вказано лише один із них, застосунок
завершиться помилкою конфігурації.

Для нових наборів даних рекомендовано використовувати
`edbo.importManifest`, оскільки manifest-імпорт підтримує mappings,
capabilities, dry-run, staging-базу та кілька Parquet-файлів.

### Старий JSON-імпорт

```text
-Dedbo.importLegacyJson=true
-Dedbo.generateReport=true
-Dedbo.openReport=true
```

JSON-файли шукаються в:

```text
<edbo.dataDir>/offers
```

## Несумісні та залежні параметри

| Умова | Результат |
|---|---|
| Задано лише `edbo.parquetOffers` | Помилка: потрібно також задати `edbo.parquetApplications`. |
| Задано лише `edbo.parquetApplications` | Помилка: потрібно також задати `edbo.parquetOffers`. |
| `edbo.reportNames=full` разом з `edbo.githubExportDirectory` | Помилка конфігурації до запуску генерації звіту. |
| `edbo.importDryRun=true` без `edbo.importManifest` | Універсальний dry-run не запускається, оскільки немає маніфесту. |
| `edbo.openReport=true`, але `edbo.generateReport=false` | Відкривати нічого; параметр не дає практичного ефекту. |
| `edbo.githubExportDirectory` збігається з `edbo.reportDirectory` | Окрема повторна генерація GitHub export не виконується. |
| Невідоме значення `edbo.reportNames` | Помилка з переліком допустимих значень: `initials`, `full`, `hidden`. |
