# Отчёт об аудите ScreenTranslator v1.5.6

Дата: 2026-11-12. Область: `build3.zip` (весь Kotlin-код, Gradle-конфигурация, ресурсы, манифест).

## Итог

| Категория | Найдено | Исправлено | Требует устройства |
|---|---|---|---|
| Critical / High | 6 | 6 | 0 |
| Medium | 14 | 13 | 1 |
| Low | 8 | 6 | 2 |
| Зависимости (OSV.dev) | 1 advisory | 0 — advisory недостижим | 0 |

Итоговая проверка: `compileDebugKotlin` ✅, `assembleDebug` ✅, `testDebugUnitTest` ✅ (28 тестов), `minifyReleaseWithR8` ✅.

---

## Critical / High

### 1. Текст экрана уходил в Google без согласия пользователя
`core/model/TranslatorModels.kt`, `core/settings/OverlaySettingsRepository.kt`, `core/translation/TranslationRepository.kt`

`offlineOnlyMode` по умолчанию был `false`, а онлайн-эндпоинт `translate.googleapis.com` вызывался сразу после первого запуска. Пользователь не давал согласия ни в каком виде — единственное упоминание сети было мелкой подписью на дашборде. Весь распознанный текст чужих экранов (переписки, почта, банкинг) отправлялся третьей стороне.

**Исправлено:** приватный режим включён по умолчанию; при первом запуске показывается диалог согласия с прямым описанием того, что уходит в сервис перевода Google; добавлен глобальный `OfflinePrivacyGuard` — единственная точка выхода в сеть проверяет флаг, и отключить его из настроек «в обход» нельзя. В приватном режиме не выполняется даже скачивание моделей ML Kit.

### 2. Приватный режим не соблюдался из-за переопределения параметра
`core/translation/TranslationRepository.kt`

`translateOnlineHttpOnly()` перечитывал глобальную настройку вместо переданного параметра `offlineOnly`. Вызов с `offlineOnly = true` всё равно уходил в сеть.

**Исправлено:** флаг протянут явно через все уровни; добавлен `OfflinePrivacyGuard` как второй рубеж.

### 3. Текст экрана передавался в query-параметре URL
`core/translation/TranslationRepository.kt`

Весь распознанный текст шёл в `?q=...`, то есть попадал в access-логи сервера, прокси и историю браузера.

**Исправлено:** `POST` с текстом в теле запроса. Проверено: эндпоинт принимает POST и сохраняет построчный формат ответа с эхом оригинала.

### 4. Пакетный перевод мог положить перевод на чужой блок экрана
`core/translation/TranslationRepository.kt`

Блоки склеивались переводом строки, результат резался по строкам, и при совпадении количества строк (но разных границах) перевод **молча** попадал на другой элемент экрана.

**Исправлено:** Google возвращает эхо оригинала для каждой строки — соответствие теперь **доказывается** сверкой эха с отправленным, и только при полном совпадении используется пакетный ответ. Иначе каждый блок переводится отдельно (с ограничением в 4 параллельных запроса). Регресс-тест: `batch alignment is accepted only when the server echoes the same lines`.

### 5. Нормализация кириллических омоглифов портила английские слова и цифры
`core/ocr/OcrEngine.kt`

Подмена применялась ко всему тексту целиком, когда `sourceLang == "ru"`. «The» → «Тне», «Mobile» → «Моvilе», «2024» → «2О24», «300» → «з00». Перевод поверх экрана получался неверным.

**Исправлено:** подмена применяется только внутри слов, где уже есть настоящая кириллица, и только если ML Kit не назвал для строки другой язык (`Text.Line.getRecognizedLanguage()`). Цифры из карты убраны. Регресс-тесты: `latin words on a russian screen are not mangled into pseudo-cyrillic`, `digits are never converted to cyrillic lookalikes`, `mixed cyrillic word with latin lookalikes is repaired`.

### 6. Foreground-сервис без `startForeground()` → падение процесса
`service/FloatingOverlayService.kt`

`MainActivity` вызывает `startForegroundService()`, но ветки ошибок в `onStartCommand` уходили в `stopSelf()` **без** `startForeground()`. На Android 12+ это `ForegroundServiceDidNotStartInTimeException` — процесс убивается.

**Исправлено:** `startForeground()` вызывается первой строкой в `onStartCommand`, до всех проверок. Порядок теперь строго соответствует документации Android 14: `createScreenCaptureIntent()` → FGS → `getMediaProjection()`.

---

## Medium

| # | Проблема | Файл | Исправление |
|---|---|---|---|
| 1 | Шрифты без кириллицы: весь русский UI уходил в Roboto, `Bold`/`SemiBold` не работали (229 глифов, только Regular) | `res/font/*.ttf`, `ui/theme/Type.kt` | Поставлены настоящие JetBrains Mono v2.304 (1363 глифа, 122 кириллических, веса 400/500/600/700). Проверено разбором `cmap`/`OS-2` |
| 2 | Декодирование фото из галереи в UI-потоке → ANR/OOM (48 МБ на фото 4000×3000) | `ui/SandboxScreen.kt` | Декодирование и уменьшение в `Dispatchers.IO`, освобождение исходного битмапа |
| 3 | `FLAG_SECURE` не установлен — история и сырой OCR-текст снимались скриншотами | `MainActivity.kt` | `window.setFlags(FLAG_SECURE, FLAG_SECURE)` |
| 4 | Буфер обмена: текст с чужого экрана без метки чувствительности | `ui/HistoryScreen.kt` | `ClipDescription.EXTRA_IS_SENSITIVE`, безопасный `as?`, `applicationContext` в Toast |
| 5 | Секреты из `.env` компилируются в BuildConfig → извлекаются из APK | `app/build.gradle.kts` | `GEMINI_API_KEY` добавлен в `ignoreList` плагина Secrets |
| 6 | Release-сборка без обфускации | `app/build.gradle.kts`, `app/proguard-rules.pro` | `isMinifyEnabled`/`isShrinkResources` включены, правила keep для ML Kit/Room/моделей |
| 7 | `saveToPrefs` выполнялся внутри лямбды `MutableStateFlow.update` → повторные записи на диск | `core/settings/OverlaySettingsRepository.kt` | `updateAndGet` + запись вне лямбды; запись с debounce 400 мс; `persistNow()` при уходе с activity и при остановке сервиса |
| 8 | Ошибка перевода возвращала `"[Ожидание сети: <исходный текст>]"` — исходный текст экрана попадал в оверлей как «перевод» | `core/translation/TranslationRepository.kt` | Ошибки — данные (`TranslationStatus`), а не строка-маркер; неуспешные блоки не рисуются, пользователю показывается диагностика без исходного текста |
| 9 | `take(1800)` молча обрезал длинный текст | `core/translation/TranslationRepository.kt` | Разбиение по границам предложений, склейка обратно; лимит 4000 символов на запрос |
| 10 | `downloadModelIfNeeded()` вызывался на каждый блок | `core/translation/TranslationRepository.kt` | Модель скачивается один раз на пару языков |
| 11 | Миграция Room была мёртвой: `version = 1` при зарегистрированной `MIGRATION_1_2`; README утверждал обратное | `data/local/AppDatabase.kt` | Версия схемы — 2, миграция создаёт оба индекса, `exportSchema = true`, схемы в `app/schemas/` |
| 12 | Двойной/тройной перевод: ручной тап во время авто-перевода запускал вторую трансляцию | `service/AutoTranslationController.kt` | Единый CAS-флаг, при конкуренции ставится `pendingRetranslate` и выполняется ровно один повтор |
| 13 | Устаревший перевод песочницы перезаписывал состояние нового сценария | `ui/ScreenTranslatorViewModel.kt` | Отмена предыдущей задачи + `ensureActive()` перед записью состояния |

---

## Low

- Гонка `isTranslatingAtomic` при остановке авто-режима — флаг больше не сбрасывается из-под работающего перевода.
- `rowPadding / pixelStride` в `ScreenCaptureManager` заменён на точное `rowStride / pixelStride` + `rewind()` буфера.
- `overlayView!!` в сервисе заменён на безопасную проверку.
- `stopForeground(STOP_FOREGROUND_REMOVE)` в `onDestroy` — уведомление больше не «залипает» в шторке.
- Поиск по истории шёл без debounce → добавлен `debounce(300)`.
- Выборка истории без `LIMIT` → ограничена 500 записями.
- Счётчик «Все записи» показывал число отфильтрованных → добавлен отдельный `totalHistoryCount`.
- Терминальный фон рисовал ~8000 `drawCircle` за кадр → заменён на одну текстуру с `BitmapShader`.
- `asImageBitmap()` вызывался в теле композиции → обёрнут в `remember`.
- Слайдер масштаба шрифта (0.9–1.75) расходился с `coerceIn(0.85, 1.8)` в репозитории → диапазоны согласованы.
- `transBlock!!` в песочнице → безопасный доступ.
- `framesCapturedCount` в песочнице показывал ложные данные → счётчик не трогается.
- `ExampleUnitTest` падал бы без `isReturnDefaultValues = true` (создаёт `android.graphics.Rect()`).

---

## Зависимости

Аудит OSV.dev по 16 прямым зависимостям (runtime + build + test): **единственное** срабатывание — `GHSA-r937-wjx7-w2jp` / **CVE-2026-53914** (CWE-502, небезопасная десериализация в build-кэше Kotlin, CVSS 6.7).

**Достижимость: нет.** Уязвимый код находится в модуле **KAPT** (`JavaClassCacheManager`, десериализация `java-cache.bin` через `ObjectInputStream`). Проект использует **KSP** (`ksp(libs.androidx.room.compiler)`); `kapt` и `annotationProcessor` в конфигурации отсутствуют полностью. Сборка в рантайм не поставляется.

Обновление до Kotlin ≥ 2.4.20 (единственная версия с исправлением) сейчас невозможно: KSP выпускается максимум до 2.3.13, а KSP 2.4.x не существует. Запись зависит от локального доступа к `~/.gradle/caches` — то есть от уже скомпрометированной машины разработчика.

---

## Что осталось на проверку на устройстве

1. **Качество распознавания кириллицы.** Отдельной кириллической модели у ML Kit нет; используется многоязычная. Нужен A/B-тест кириллического и латинского распознавателя на реальных скриншотах.
2. **Возврат из приватного режима в онлайн.** Диалог согласия и переключатель проверены только на уровне кода — нужен прогон на устройстве с Android 12–16.

---

## Приложение: ложные срабатывания, отсечённые при триаже

- **Android 14 / MediaProjection multi-use** — приложение **соответствует** требованиям: callback регистрируется до `createVirtualDisplay`, `createVirtualDisplay` вызывается один раз на экземпляр, FGS поднимается до `getMediaProjection()`.
- **`FLAG_SECURE` на окне оверлея сознательно не установлен**: secure-окно вырезается из MediaProjection-захвата, и OCR потерял бы текст под плашкой перевода.
- **`transBlock!!`** — был безопасен (условие проверяло `isNullOrBlank`); заменён на безопасный доступ для устойчивости к рефакторингу.
