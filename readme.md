# EDBO Insights

**EDBO Insights** — локальний аналітичний інструмент для імпорту, нормалізації та дослідження даних вступної кампанії.

Звіт дозволяє аналізувати кількість заяв, рейтинги закладів освіти, спеціальностей і освітніх програм, розподіл конкурсних балів і пріоритетів, співвідношення бюджетних та контрактних заяв, а також зміни показників у часі.
Уся аналітика виконується локально. Після генерації звіт працює без серверної частини, зовнішніх API та мережевих залежностей, тому його можна відкривати безпосередньо у браузері

Проєкт підтримує SQLite і Parquet, формує робочу SQLite-базу та генерує автономний HTML-звіт.

> Проєкт не є офіційним сервісом ЄДЕБО. Він призначений для дослідницької, навчальної та прикладної аналітики на основі наданих наборів даних.

## GitHub Pages

Публічна демонстраційна версія інтерактивного звіту доступна через GitHub Pages:

🌐 **[Відкрити онлайн-демонстрацію EDBO Insights](https://conteyner.github.io/edbo_insights/)**

> [!WARNING]
> Демонстраційний звіт побудовано на анонімізованих даних лише за
> 19–20 липня 2026 року. Він демонструє можливості проєкту та не
> відображає повний перебіг вступної кампанії.

## Демонстрація
> Демонстраційні дані актуальні станом на 26.07.2026

![general_data.png](docs/images/26/general_data.png)

<details>
<summary><strong>Показати більше</strong></summary>

![top.png](docs/images/26/top.png)
----
![workspace_top.png](docs/images/26/workspace_top.png)
![spec_and_uni.png](docs/images/26/spec_and_uni.png)
![score_and_prior.png](docs/images/26/score_and_prior.png)
----
![budget_contract.png](docs/images/26/budget_contract.png)
![treemap.png](docs/images/26/treemap.png)
![treemap_full_view.png](docs/images/26/treemap_full_view.png)

------------
![university_growth.png](docs/images/26/university_growth.png)
![speciality_growth.png](docs/images/26/speciality_growth.png)

------
![competition.png](docs/images/26/competition.png)
![competition_full_view.png](docs/images/26/competition_full_view.png)
![competition_info.png](docs/images/26/competition_info.png)

-----
![artiekra.png](docs/images/26/artiekra.png)
![artiekra_compare.png](docs/images/26/artiekra_compare.png)
![artiekra_cult.png](docs/images/26/artiekra_cult.png)
![artiekra_med.png](docs/images/26/artiekra_med.png)
![artiekra_low_res.png](docs/images/26/artiekra_low_res.png)
![artiekra_close.png](docs/images/26/artiekra_close.png)
![artiekra_high_res.png](docs/images/26/artiekra_high_res.png)
![artiekra_KNU.png](docs/images/26/artiekra_KNU.png)
![artiekra_radial.png](docs/images/26/artiekra_radial.png)
![ariekra_radial_KNU.png](docs/images/26/ariekra_radial_KNU.png)
![artiekra_radial_KPI.png](docs/images/26/artiekra_radial_KPI.png)
</details>

## Вимоги

- JDK;
- Apache Maven;
- Node.js (опціонально, для JavaScript-тестів Leiden).

## Portable-версія

Готові portable-збірки доступні на сторінці
[GitHub Releases](https://github.com/Conteyner/edbo_insights/releases).

Portable-версія вже містить Java Runtime, тому для її запуску не потрібно
встановлювати JDK, Maven або налаштовувати середовище розробки.

Доступні збірки:

- **Windows x64**;
- **macOS ARM64** для комп’ютерів Mac із процесорами Apple Silicon.

> [!IMPORTANT]
> Після завантаження архів потрібно повністю розпакувати.
> Не запускайте виконуваний файл окремо від каталогів `app` і `runtime`.

### Windows portable
- Завантажте Windows-архів зі сторінки Releases.
- Повністю розпакуйте його.
- Відкрийте файл:
```app\EDBO Insights.cfg```

У наявному розділі [JavaOptions] додайте шлях до свого
manifest.json:

```java-options=-Dedbo.importManifest=C:/EDBO-Data/manifest.json```

Наприклад:

```[JavaOptions]
java-options=-Djpackage.app-version=1.0
java-options=-Dedbo.importManifest=D:/Downloads/EDBO-Data/manifest.json
java-options=-Dedbo.importDryRun=false
java-options=-Dedbo.generateReport=true
java-options=-Dedbo.openReport=true
java-options=-Dedbo.reportNames=initials
```

## Швидкий запуск

Системні параметри передаються у форматі:

```text
-Dназва.параметра=значення
```

У IntelliJ IDEA їх потрібно додавати до поля **VM options**.

### 1. Перевірити джерело без імпорту

Використовуйте цей режим перед першим реальним імпортом:

```bash
mvn -Dedbo.importManifest="C:\EDBO\import.json" -Dedbo.importDryRun=true -Dedbo.generateReport=false -Dedbo.openReport=false exec:java -Dexec.mainClass=org.as.edbo.Main
```

Dry-run:

- перевіряє маніфест і джерело;
- показує кількість пропозицій і заяв;
- визначає зіставлення стовпців;
- показує доступні можливості;
- не створює і не замінює робочу базу.

`dateTrends=false` під час dry-run є нормальним: остаточне значення визначається після реального імпорту.

### 2. Імпортувати дані та відкрити локальний звіт

```bash
mvn -Dedbo.importManifest="C:\EDBO\import.json" -Dedbo.importDryRun=false -Dedbo.generateReport=true -Dedbo.openReport=true -Dedbo.reportNames=initials exec:java -Dexec.mainClass=org.as.edbo.Main
```

За стандартної конфігурації звіт буде створено тут:

```text
edbo-data/report/index.html
```

### 3. Створити звіт з уже готової робочої бази

Укажіть каталог, у якому розташована робоча база, та ім’я її файла:

```bash
mvn -Dedbo.dataDir="C:\EDBO\data" -Dedbo.databaseName="edbo.db" -Dedbo.generateReport=true -Dedbo.openReport=true -Dedbo.reportNames=initials exec:java -Dexec.mainClass=org.as.edbo.Main
```

У цьому прикладі застосунок відкриє базу:

```text
C:\EDBO\data\edbo.db
```

Звіт за замовчуванням буде створено в:

```text
C:\EDBO\data\report\index.html
```

Параметри:

- `edbo.dataDir` — шлях до каталогу з робочою базою;
- `edbo.databaseName` — ім’я файла SQLite-бази;
- `edbo.reportDirectory` — необов’язковий шлях до каталогу звіту відносно `edbo.dataDir`.

Наприклад, для окремого каталогу звіту:

```bash
mvn -Dedbo.dataDir="C:\EDBO\data" -Dedbo.databaseName="edbo.db" -Dedbo.reportDirectory="generated-report" -Dedbo.generateReport=true -Dedbo.openReport=true -Dedbo.reportNames=initials exec:java -Dexec.mainClass=org.as.edbo.Main
```

У цьому випадку звіт буде створено в:

```text
C:\EDBO\data\generated-report\index.html
```

Не задавайте `edbo.importManifest`, якщо потрібно лише сформувати звіт з уже готової робочої бази.


## Мінімальний маніфест

### SQLite

```json
{
  "schemaVersion": 1,
  "datasetId": "admission-2026",
  "format": "sqlite",
  "source": "source.db",
  "offersTable": "offers",
  "applicationsTable": "applications"
}
```

### Parquet

```json
{
  "schemaVersion": 1,
  "datasetId": "admission-2026",
  "format": "parquet",
  "offers": "offers.parquet",
  "applications": "applications.parquet"
}
```

Якщо назви стовпців відрізняються від підтримуваних псевдонімів, додайте секцію `mapping`.

## Режими відображення імен

| Значення | Результат |
|---|---|
| `initials` | Прізвище та ініціали |
| `full` | Повне ім’я для приватної локальної роботи |
| `hidden` | Технічний підпис без імені |

## Документація

- [Параметри запуску](docs/configuration.md)
- [Схема імпорту](docs/import-schema-v1.md)
- [Зіставлення ідентичностей](docs/identity-matching.md)
- [Метрики аналітики](docs/analytics-metrics.md)
- [Реалізація Leiden](docs/leiden-implementation.md)
- [Архітектура звіту](docs/report-architecture.md)

