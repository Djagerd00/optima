# OPTIMA — Smart Phone Optimizer

Android-приложение для анализа, диагностики и безопасной оптимизации смартфона.
Kotlin · Jetpack Compose · Material 3 · MVVM + Clean Architecture · Coroutines/StateFlow · Room · DataStore · WorkManager.
Android 8.0+ (minSdk 26), targetSdk 35. Языки: русский и английский.

> English summary: a native Android optimizer that only uses real Android APIs — no fake "RAM boost" or "CPU cooling".
> Build with Android Studio or `./gradlew assembleDebug`. See `docs/` for architecture and the feature/limitations report.

## Что внутри

| Модуль | Где в коде | Кратко |
|---|---|---|
| A. Dashboard | `ui/dashboard` | Индекс здоровья (прозрачная формула), память, RAM, батарея, температура, полное сканирование, рекомендации |
| B. Smart Scanner | `ui/cleaner/Scanner*`, `data/files` | Крупные файлы, дубликаты (SHA-256), старые загрузки, APK, временные файлы, миниатюры, логи, пустые папки, кэш |
| C. Storage Manager | `ui/cleaner/StorageManager.kt`, `FilesScreen.kt` | Категории, загрузки, размеры папок, сортировка, удаление выбранного |
| D. Performance Monitor | `ui/performance/SystemMonitor.kt` | RAM, частоты ядер, SoC/кластеры, тепловой статус и запас, история 24 ч |
| E. Battery Intelligence | `ui/performance/Battery.kt` | Уровень, t°, напряжение, ток, циклы, оценка ёмкости, сеансы зарядки, история, рекомендации |
| F. App Manager | `ui/apps/AppManager.kt` | Список, размеры, даты, запуск, настройки, удаление, неиспользуемые |
| G. Privacy Center | `ui/apps/PrivacyCenter.kt` | Камера/микрофон/геолокация, спецдоступ, оценка риска, проверки безопасности устройства |
| H. Game Mode | `ui/game`, `data/game` | Избранные игры, «Не беспокоить», яркость, мониторинг t° в уведомлении, история сессий |
| I. AI Assistant | `ui/assistant`, `domain/usecase/InsightEngine.kt` | Локальный экспертный движок: объяснения, приоритеты, пошаговые инструкции |
| J. History & Reports | `ui/history`, `data/work` | Сканирования, очистки, графики температуры/памяти/батареи, еженедельный отчёт |

## Сборка

### Требования
- Android Studio Ladybug (2024.2) или новее, JDK 17 (встроенный JBR подходит);
- Android SDK Platform 35 (Studio предложит установить);
- интернет при первой синхронизации Gradle (загрузка зависимостей).

### Android Studio
1. **File → Open** → папка `optima`.
2. Дождитесь Gradle Sync.
3. Подключите телефон с включённой отладкой по USB и нажмите **Run ▶**,
   или **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.

### Командная строка
```bash
./gradlew testDebugUnitTest      # юнит-тесты доменной логики
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk (R8, shrink)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Для командной строки нужен `ANDROID_HOME` или файл `local.properties` с `sdk.dir=...`.

### Подпись release
Без настроек release-APK подписывается debug-ключом (устанавливается, но не для публикации).
Для своей подписи создайте ключ и `keystore.properties` в корне проекта (файл в `.gitignore`):
```bash
keytool -genkeypair -v -keystore optima.jks -alias optima -keyalg RSA -keysize 2048 -validity 10000
```
```properties
storeFile=optima.jks
storePassword=...
keyAlias=optima
keyPassword=...
```

### APK без Android Studio (GitHub Actions)
В проект включён `.github/workflows/android.yml`. Загрузите проект в репозиторий GitHub —
workflow прогонит тесты и соберёт debug и release APK. Готовые файлы: вкладка **Actions → последний запуск → Artifacts → `optima-apk`**.

## Первый запуск и разрешения
Каждое разрешение запрашивается в момент, когда нужно функции, с объяснением; без него функция работает в ограниченном режиме.
Полный список с назначением — в приложении: **Профиль → Разрешения**, а также в `docs/REPORT.md`.
У приложения **нет разрешения на интернет**: все данные остаются на устройстве.

## Версии библиотек
Используется проверенный совместимый набор: AGP 8.7.3, Gradle 8.11.1, Kotlin 2.0.21, KSP 2.0.21-1.0.28,
Compose BOM 2024.12.01, Room 2.6.1, WorkManager 2.10.0, Navigation 2.8.5, Lifecycle 2.8.7 (см. `gradle/libs.versions.toml`).
Обновлять — через AGP Upgrade Assistant в Android Studio. Перед публикацией в Google Play проверьте актуальное требование
к targetSdk и заполните декларации для `QUERY_ALL_PACKAGES` и `MANAGE_EXTERNAL_STORAGE`.

## Структура
```
app/src/main/java/com/optima/optimizer/
├── domain/        модели, интерфейсы репозиториев, чистая логика (индекс здоровья, дубликаты, батарея, ассистент, отчёты)
├── data/          Android API: system/ (батарея, RAM, CPU, термо), files/ (индекс, удаление, кэш), apps/, db/ (Room),
│                  prefs/ (DataStore), history/, game/ (сервис мониторинга), work/ (WorkManager)
├── di/            AppContainer — ручной DI
├── core/          разрешения, системные интенты, уведомления
└── ui/            тема и компоненты, навигация, экраны 10 модулей + профиль/настройки
app/src/test/      юнит-тесты доменного слоя (JUnit 4)
docs/              ARCHITECTURE.md, REPORT.md, QA_CHECKLIST.md
```
