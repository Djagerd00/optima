# OPTIMA — архитектура

## Слои (Clean Architecture + MVVM)

```
┌──────────────────────────── ui (Compose) ────────────────────────────┐
│ Screens ── collectAsStateWithLifecycle ──> ViewModel (StateFlow)     │
│ theme/ components/ navigation/ common/ (InsightUi, DeletionHost)     │
└───────────────┬──────────────────────────────────────────────────────┘
                │ AppContainer (ручной DI, lazy)
┌───────────────▼──────────── domain (чистый Kotlin) ──────────────────┐
│ model/  — DeviceSnapshot, FileItem, ScanReport, AppInfo, Insight…    │
│ repository/ — интерфейсы                                             │
│ usecase/ — HealthScoreCalculator, JunkAnalyzer, DuplicateDetector,   │
│            BatteryStatsAnalyzer, PrivacyRiskScorer, InsightEngine,   │
│            WeeklyReportBuilder, FileClassifier                       │
└───────────────▲──────────────────────────────────────────────────────┘
                │ реализации
┌───────────────┴──────────── data (Android) ──────────────────────────┐
│ system/  BatteryReader, MemoryReader, CpuReader, ThermalReader,      │
│          StorageReader → DeviceRepositoryImpl                        │
│ files/   FileIndexer, FingerprintReader, FileDeletionService,        │
│          CacheInspector → StorageRepositoryImpl                      │
│ apps/    AppsRepositoryImpl, PrivacyRepositoryImpl, UsageStatsReader │
│ db/      Room (замеры, сканирования, очистки, игры)                  │
│ prefs/   DataStore (настройки, состояние для восстановления)         │
│ game/    GameMonitorService (FGS specialUse), GameProfileController  │
│ work/    MetricsSamplerWorker (15 мин), WeeklyReportWorker (7 дней)  │
└──────────────────────────────────────────────────────────────────────┘
```

Доменный слой не зависит от Android и покрыт юнит-тестами (`app/src/test`). Он компилируется и тестируется
обычным JVM-компилятором Kotlin.

## Потоки данных

* **Живые показатели**: `DeviceRepository.observe(interval)` — холодный Flow, опрос на `Dispatchers.IO`,
  ViewModel превращает его в `StateFlow` через `stateIn(WhileSubscribed(5000))` — опрос идёт только пока экран виден.
* **История**: `MetricsSamplerWorker` раз в ~15 мин пишет `MetricSampleEntity`; экраны дополнительно сохраняют
  замер не чаще раза в 10 минут (`addSampleIfStale`). Хранение — 90 дней.
* **Файловый индекс** общий для «Сканера» и «Хранилища» (`StorageRepository.index: StateFlow`), после удаления
  записи убираются из индекса без повторного сканирования (`forget`).
* **Удаление** — единый `DeletionCoordinator`: подтверждение в приложении → план (`DeletionPlan.Direct` /
  `SystemRequest` с `IntentSender` из `MediaStore.createDeleteRequest/createTrashRequest`) → проверка, что файлы
  действительно исчезли → запись в историю.
* **Ассистент**: `AppContainer.diagnostics()` собирает `DiagnosticsInput` (снимок, последний скан, статистика
  батареи, приватность, приложения, уровни доступа) → `InsightEngine.build()` → `Insight(type, values, priority)`.
  Тексты локализуются в UI (`InsightUi.kt`) из реальных значений, никакой генерации «из воздуха».

## Доступ к файлам (Scoped Storage)

| Android | Без разрешений | Медиа (runtime) | «Все файлы» |
|---|---|---|---|
| 8–10 | — | READ/WRITE_EXTERNAL_STORAGE → полный обход ФС (legacy, `requestLegacyExternalStorage`) | — |
| 11–12 | — | READ_EXTERNAL_STORAGE → MediaStore (фото/видео/аудио) | MANAGE_EXTERNAL_STORAGE → обход ФС |
| 13+ | — | READ_MEDIA_IMAGES/VIDEO/AUDIO → MediaStore | MANAGE_EXTERNAL_STORAGE → обход ФС |

`Android/data` и `Android/obb` никогда не индексируются и не удаляются. В медиа-режиме каждое удаление
подтверждается системным диалогом Android.

## Потоки и жизненный цикл
* Тяжёлая работа — только `Dispatchers.IO/Default` (`withContext`, `flowOn`, `channelFlow`).
* Сканирование отменяемо (`ensureActive` в обходе ФС и при поиске дубликатов).
* `collectAsStateWithLifecycle` + `WhileSubscribed` исключают работу в фоне; ViewModel не держат `Context` Activity.
* Игровой мониторинг — foreground service `specialUse`, запускается только пользователем; при завершении/убийстве
  сервиса восстанавливаются «Не беспокоить» и яркость (сохранены в DataStore).

## UI и дизайн-система
`ui/theme` — палитра Premium Dark (#090D16, #121A27, #35C8FF, #36E0BD, #FFFFFF, #8B9AAF), типографика с
табличными цифрами для метрик, формы. `ui/components` — карточки, круговые гейджи с градиентом и анимацией,
линейные/столбчатые графики на Canvas (без сторонних библиотек), чипы, сегментированные вкладки, баннеры.
Навигация: Navigation Compose, нижняя панель из 5 вкладок; внутренние вкладки — `SegmentedTabs`.

## Локализация
`res/values` (EN) и `res/values-ru` (RU), 607 строк и 29 массивов; ключи и форматные аргументы проверяются
скриптом при генерации. Язык выбирается в настройках (AppCompat per-app locales, Android 8+), `locales_config.xml`
для системного выбора на Android 13+.

## Ключевые решения
* **Ручной DI** вместо Hilt — меньше генерации и зависимостей, проще сборка.
* **Собственные графики** — полный контроль над стилем и отсутствие внешних зависимостей.
* **Rule-based «AI»** — работает офлайн, объяснимо, без сетевых разрешений; каждая рекомендация связана с
  измеренными данными и конкретным действием.
