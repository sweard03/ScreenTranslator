<div align="center">

<img src="docs/screenshots/icon.jpg" width="120" alt="ScreenTranslator"/>

# ScreenTranslator

**Переводчик экрана в реальном времени для Android**

Распознаёт текст поверх любого приложения и рисует перевод прямо на экране.
OCR и перевод — на устройстве. Интерфейс — монохромный терминал.

[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/nougat)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.09-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![ML Kit](https://img.shields.io/badge/ML%20Kit-on--device-FF6F00?logo=google&logoColor=white)](https://developers.google.com/ml-kit)
[![Version](https://img.shields.io/badge/version-1.5.6%20(12)-informational)](https://github.com/sweard03/ScreenTranslator/releases/latest)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**EN** — ScreenTranslator is a real-time Android screen translator. It captures the display with
`MediaProjection`, recognizes text on-device with ML Kit, translates it (online or fully offline)
and draws the translation over the original UI in a floating overlay.

</div>

![Главный экран](docs/screenshots/main.jpg)

---

## Содержание

- [Возможности](#возможности)
- [Как это работает](#как-это-работает)
- [Приватность и безопасность](#приватность-и-безопасность)
- [Установка](#установка)
- [Первый запуск](#первый-запуск)
- [Сборка из исходников](#сборка-из-исходников)
- [Архитектура](#архитектура)
- [Технологии](#технологии)
- [Тесты и качество](#тесты-и-качество)
- [Ограничения](#ограничения)
- [Документация](#документация)

## Возможности

| | |
|---|---|
| **Перевод поверх любых приложений** | Плавающий оверлей (`SYSTEM_ALERT_WINDOW`) заменяет текст на экране, не переключая приложение. Работает в браузере, мессенджерах, играх и PDF-читалках. |
| **Два режима** | **Авто** — перевод обновляется сам после остановки прокрутки (интервал 1–4 с). **Тап** — перевод только по нажатию на плавающую кнопку, экран остаётся неподвижным. |
| **OCR на устройстве** | Google ML Kit: латиница, китайский, японский, корейский. Кириллица распознаётся многоязычной моделью с нормализацией омоглифов (`А`→`A`, `е`→`e` и т.п.). |
| **12 языков перевода** | Английский, русский, китайский, японский, корейский, немецкий, испанский, французский, итальянский, португальский, турецкий, арабский. |
| **Онлайн + офлайн** | Быстрый пакетный перевод через `translate.googleapis.com` с автоматическим откатом на локальную модель ML Kit. Либо полностью офлайн-режим. |
| **Терминальная эстетика** | Настоящий JetBrains Mono с кириллицей, 5 тем оверлея, масштаб шрифта, прозрачность, скругления, «прятки» при прокрутке. |
| **Песочница** | Проверка перевода внутри приложения: готовые сценарии или скриншот из галереи — без выдачи разрешения на захват экрана. |
| **История** | Локальная база Room: поиск, избранное, удаление. Записи старше 90 дней удаляются автоматически, избранное — никогда. |

## Как это работает

```mermaid
flowchart LR
    A[Экран устройства] -->|MediaProjection| B[ScreenCaptureManager]
    B -->|Bitmap| C[ML Kit Text Recognition]
    C -->|RecognizedBlock| D{Приватный режим?}
    D -->|Да| E[ML Kit Translate<br/>на устройстве]
    D -->|Нет| F[translate.googleapis.com<br/>POST, пакетно]
    F -->|нет сети / ошибка| E
    E --> G[Overlay поверх приложения]
    F --> G
```

1. Пользователь выдаёт разрешение на захват экрана (`MediaProjection`) и показ поверх других приложений.
2. Foreground-сервис раз в N секунд снимает кадр, обрезает системные панели и отправляет его в OCR.
3. Блоки текста фильтруются от заголовков, авторов и служебных подписей.
4. Текст переводится пакетно; соответствие «блок ↔ перевод» проверяется по эху оригинала, которое возвращает сервер. При несовпадении — повтор по одному блоку.
5. Оверлей рисует перевод в тех же координатах, подбирая фон, цвет и размер шрифта под оригинал.

## Приватность и безопасность

Это не «ещё один переводчик», который молча отправляет всё на сервер. Приложение спроектировано так,
чтобы текст с экрана оставался на устройстве, пока пользователь явно не разрешит обратное.

- **Приватный режим включён по умолчанию.** При первом запуске показывается диалог с прямым
  предупреждением: в онлайн-режиме распознанный текст (включая переписки и почту) уходит в Google.
  До выбора пользователя сеть заблокирована.
- **Единая точка выхода в сеть.** `OfflinePrivacyGuard` проверяется в `TranslationRepository` —
  обойти флаг из настроек или кода нельзя.
- **Текст не попадает в URL.** Запрос уходит методом `POST` с текстом в теле, а не в query-параметре,
  который осел бы в access-логах сервера и прокси.
- **`FLAG_SECURE` на главном экране.** История и песочница не снимаются скриншотами и не видны
  приложениям с доступом к записи экрана.
- **Буфер обмена.** Скопированный перевод помечается `ClipDescription.EXTRA_IS_SENSITIVE` и не
  показывается в системном превью.
- **База не уходит в бэкап.** `screen_translator.db` исключена из облачного резервного копирования
  и переноса на новое устройство.
- **Никаких API-ключей в APK.** Онлайн-эндпоинт не требует ключа; `.env` в репозиторий не попадает.

> ⚠️ Онлайн-режим использует неофициальный эндпоинт `translate.googleapis.com`. Он не документирован
> и может измениться. Если это произойдёт, приложение явно перейдёт в офлайн-режим, а не будет молча
> возвращать оригинал.

## Установка

Готовые APK — в разделе [**Releases**](https://github.com/sweard03/ScreenTranslator/releases/latest).

| Файл | Размер | Для кого |
|---|---|---|
| `ScreenTranslator-v1.5.6-arm64-v8a.apk` | ~31,8 МБ | **Рекомендуется.** Телефоны 2017 года и новее |
| `ScreenTranslator-v1.5.6-armeabi-v7a.apk` | ~23,2 МБ | Старые 32-битные устройства |
| `ScreenTranslator-v1.5.6-universal.apk` | ~104,6 МБ | Все архитектуры сразу; если не знаете свою |

Разница в размере — нативные библиотеки ML Kit: ~27 МБ **на каждую** ABI. В универсальном APK
~99 МБ из 105 — это `.so`-файлы.

**Требования:** Android 7.0 (API 24) и выше, ~150 МБ свободного места, желательно 2 ГБ ОЗУ.

Установка:

1. Скачайте APK на телефон.
2. Откройте файл через «Файлы» или «Загрузки».
3. Разрешите «Установка из неизвестных источников» для файлового менеджера.
4. Установите. Если приложение уже подписано другим ключом — сначала удалите старую версию.

<details>
<summary>SHA-256 контрольные суммы</summary>

```
5ca7f1c10a6fde55eb2f11c7e62a310b5931bdf7ff065eef007a6b12097060de  arm64-v8a
88f3342b2a54c24d987f74bbb018687df3383f6d35947ec6f15159cdc7807636  armeabi-v7a
45c7c189554ff76b7da2359a7f8332069866f6177c7832d963f41cb43876f283  universal
```

</details>

## Первый запуск

1. **Согласие на обработку текста.** Выберите «Приватный режим» (рекомендуется) или «Онлайн-перевод».
2. **Разрешение поверх других приложений** — откроется системный экран настроек.
3. **Разрешение на захват экрана** — стандартный диалог Android.
4. **Уведомления** (Android 13+) — для постоянного уведомления foreground-сервиса.
5. Нажмите **«Запустить перевод экрана»** и сверните приложение: оверлей появится поверх
   последнего открытого приложения.

Остановить перевод можно из уведомления или с главного экрана.

## Сборка из исходников

**Требования:** JDK 17+ (подойдёт JBR из Android Studio), Android SDK Platform 36.1.
Gradle скачает SDK-компоненты при первом запуске.

```bash
git clone https://github.com/sweard03/ScreenTranslator.git
cd ScreenTranslator

# Debug-сборка
./gradlew :app:assembleDebug

# Тесты + release-lint
./gradlew :app:testDebugUnitTest :app:lintVitalRelease

# Release-сборка (нужен свой keystore)
KEYSTORE_PATH=/path/to/upload-key.jks \
STORE_PASSWORD=... \
KEY_PASSWORD=... \
./gradlew :app:assembleRelease
```

Сборка под конкретную архитектуру (в AGP 9 DSL `splits` удалён, используется `ndk.abiFilters`):

```bash
./gradlew :app:assembleRelease -PtargetAbi=arm64-v8a
./gradlew :app:assembleRelease -PtargetAbi=armeabi-v7a
```

> **Важно:** ключ подписи в репозитории отсутствует и не должен туда попадать. Без `KEYSTORE_PATH`
> release-сборка не подпишется. Для локальных экспериментов используйте debug-вариант.

### Если сборка падает

| Симптом | Решение |
|---|---|
| `java.io.IOException: Invalid file path` (AGP 9.1.1, Windows) | Удалите `local.properties` и задайте `ANDROID_HOME`. В AGP 9.1.1 файл `local.properties` на Windows иногда ломает `SdkLocator`. |
| `Keystore file not found for signing config 'debugConfig'` | Создайте `debug.keystore` или соберите через Android Studio. |
| Gradle показывает `BUILD SUCCESSFUL`, но APK старый | Запускайте с `--no-configuration-cache`: кэш конфигурации может переиспользовать старые артефакты. |
| `Unresolved reference: splits` | В AGP 9 `splits` удалён — используйте `-PtargetAbi` и `ndk.abiFilters`. |

## Архитектура

```
app/src/main/java/com/example/
├── MainActivity.kt                  # Compose-хост, разрешения, consent-диалог
├── core/
│   ├── capture/ScreenCaptureManager.kt   # MediaProjection → Bitmap
│   ├── ocr/OcrEngine.kt                  # ML Kit OCR + нормализация омоглифов
│   ├── translation/TranslationRepository.kt # POST-пакет, офлайн-фолбэк, guard
│   ├── settings/OverlaySettingsRepository.kt # SharedPreferences + StateFlow
│   └── model/TranslatorModels.kt         # языки, темы, режимы, статусы
├── data/local/                      # Room: сущность, DAO, база (schema v2)
├── service/
│   ├── FloatingOverlayService.kt    # foreground-сервис, жизненный цикл
│   ├── AutoTranslationController.kt # цикл захвата и перевода
│   └── OverlayRenderView.kt         # отрисовка оверлея
└── ui/                              # Compose-экраны и терминальные компоненты
```

Ключевые решения:

- **Пакетный перевод.** `translate.googleapis.com` обрабатывает только первый параметр `q`, поэтому
  блоки склеиваются переводом строки в один запрос, а сервер возвращает эхо оригинала для сверки.
- **Схема Room v2** с рабочей миграцией `MIGRATION_1_2` (индексы по `timestamp` и
  `(originalText, sourceLang, targetLang)`). `fallbackToDestructiveMigration` не используется,
  схема экспортируется в `app/schemas/`.
- **Release минифицируется R8** (`isMinifyEnabled = true`, `isShrinkResources = true`); правила для
  ML Kit, Room и моделей — в `app/proguard-rules.pro`.

## Технологии

| Слой | Что используется |
|---|---|
| Язык | Kotlin 2.2.10, Coroutines / Flow |
| UI | Jetpack Compose (BOM 2024.09), Material 3, JetBrains Mono |
| Захват экрана | `MediaProjection` + foreground-сервис |
| OCR | ML Kit Text Recognition 16.0.1 (Latin, Chinese, Japanese, Korean) |
| Перевод | ML Kit Translate 17.0.3 (офлайн) + `translate.googleapis.com` (онлайн) |
| Сеть | OkHttp 4.10 |
| Хранение | Room 2.7.0, SharedPreferences |
| Сборка | AGP 9.1.1, Gradle 9.3, KSP, R8 |
| Тесты | JUnit 4, Robolectric 4.16.1, Compose UI Test |

## Тесты и качество

- **28 модульных тестов** (JUnit + Robolectric), включая регрессии по безопасности: приватный режим,
  POST вместо GET, отсутствие базы в бэкапе, миграция Room.
- **`lintVitalRelease` — без замечаний.**
- Release-сборка проходит R8 и проверку подписи.

```bash
./gradlew :app:testDebugUnitTest :app:lintVitalRelease
```

Полный отчёт аудита — в [`AUDIT_REPORT.md`](AUDIT_REPORT.md): 28 находок (6 Critical/High, 14 Medium,
8 Low), из них 25 исправлены, 3 требуют проверки на реальном устройстве. Плюс 1 advisory OSV.dev,
признанный недостижимым.

## Ограничения

- **Онлайн-эндпоинт неофициальный.** `translate.googleapis.com` без API-ключа не документирован и
  может измениться в любой момент. Это осознанный компромисс ради работы без регистрации.
- **Кириллица в OCR.** Отдельной кириллической модели у ML Kit нет; качество зависит от
  многоязычной модели и может быть ниже, чем у латиницы.
- **Захват экрана.** На Android 14+ MediaProjection требует явного согласия на каждую сессию;
  некоторые приложения (банки, DRM-видео) блокируют захват через `FLAG_SECURE`.
- **Оверлей не защищён `FLAG_SECURE`.** Иначе он не попал бы в собственный захват экрана — это
  ограничение архитектуры, а не недосмотр.
- **Нет автоматических instrumented-тестов на устройстве.** Они требуют эмулятора или физического
  девайса и в CI не запускаются.

## Документация

- [`AUDIT_REPORT.md`](AUDIT_REPORT.md) — аудит безопасности и список исправлений.
- [`app/schemas/2.json`](app/schemas/2.json) — экспортированная схема Room.
- [`.env.example`](.env.example) — переменные окружения (все опциональны).

## Лицензия

Проект распространяется по лицензии [MIT](LICENSE) © 2026 sweard03. Можно свободно использовать,
изменять и распространять код при сохранении текста лицензии и уведомления об авторстве.

---

<div align="center">
<sub>Сделано с вниманием к приватности. Android — торговая марка Google LLC.</sub>
</div>
