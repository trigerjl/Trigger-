# ⚡ Trigger — Bitcoin 2.0 на вашем телефоне

**Trigger** — это не просто кошелек. Это децентрализованная экосистема, которая бросает вызов традиционным блокчейнам. Здесь нет серверов, нет комиссий посредникам и нет скрытого майнинга на фермах. Только вы и глобальная P2P-сеть.

## 🚀 Почему Trigger лучше?

*   **🌍 Никаких обязательных серверов.** Основная сеть живёт на устройствах пользователей: Iroh (Rust) и DHT-used discovery для прямого соединения. `server.js` — только вспомогательный relay/bootstrap.
*   **📡 Умный радар.** Забудьте про ручной ввод IP-адресов. Приложение само находит пиров в глобальной сети через Gossip.
*   **⛏️ Майнинг в кармане.** Добывайте TRG прямо с телефона (PoA). Никаких видеокарт и счетов за электричество.
*   **💬 Приватность.** Ваши сообщения и ключи хранятся только у вас. Никто не читает ваши чаты.

## 📸 Как это выглядит

| Кошелек | Майнинг | Радар (В сети) |
|:---:|:---:|:---:|
| ![Кошелек](https://github.com/trigerjl/Trigger-/blob/main/Screenshot_2026-11-21-20-49-49-895_com.triger.poc.jpg?raw=true) | ![Майнинг](https://github.com/trigerjl/Trigger-/blob/main/Screenshot_2026-11-21-20-50-02-378_com.triger.poc.jpg?raw=true) | ![В сети](https://github.com/trigerjl/Trigger-/blob/main/Screenshot_2026-11-21-20-51-20-843_com.triger.poc.jpg?raw=true) |

## 🛠️ Под капотом
*   **P2P:** Прямое зашифрованное соединение (QUIC).
*   **Discovery:** Mainline DHT (глобальный поиск).
*   **Консенсус:** Proof-of-Authority (PoA) с аппаратной защитой ключей.
*   **Стек:** Android (Java/Kotlin) + Native (Rust, Iroh).

## Экономика

Triger Network — утилитарная P2P-экономика: награды за полезную активность, а не за привлечение новых участников. Базовая награда за блок — 25 TRG; рефералы получают 10% / 3% / 1% только от фактических наград приглашённых. Эмиссия ограничена рекламной выручкой, часть комиссий сжигается.

Подробнее: [ECONOMY.md](ECONOMY.md).

## 📥 Начни прямо сейчас

1.  Перейди в **[Releases](https://github.com/trigerjl/Trigger-/releases)**.
2.  Скачай последний `.apk`.
3.  Установи на Android 8.0+.
4.  Открой приложение — сеть сама найдет тебя.

## Сборка и проверка

```bash
./gradlew --offline \
  -Pandroid.aapt2FromMavenOverride=/usr/lib/android-sdk/build-tools/debian/aapt2 \
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

`server.js` не нужен для работы приложения. Он используется только как дополнительный WebSocket relay/bootstrap; см. `README_SERVER.md`.

Подпись release-сборки через `local-signing.properties` или env:
`TRIGER_STORE_FILE`, `TRIGER_STORE_PASSWORD`, `TRIGER_KEY_ALIAS`, `TRIGER_KEY_PASSWORD`.

## For Developers

### Требования окружения

- **JDK 17** (как в CI/проекте), Android SDK.
- В репозитории может использоваться локальный путь SDK: задайте `sdk.dir` в `local.properties` (например, `sdk.dir=/opt/android_sdk`).
- На некоторых сборочных окружениях (Debian/упаковка) нужен override AAPT2:
  `-Pandroid.aapt2FromMavenOverride=/usr/lib/android-sdk/build-tools/debian/aapt2`
- Опционально: `local-signing.properties` в корне или переменные `TRIGER_*` для подписи release (см. выше).

### Unit-тесты

```bash
./gradlew :shared:test --offline
./gradlew :app:testDebugUnitTest --offline \
  -Pandroid.aapt2FromMavenOverride=/usr/lib/android-sdk/build-tools/debian/aapt2
```

### Instrumented-тесты (на устройстве/эмуляторе)

Требуется подключённое устройство или запущенный AVD с **Android Keystore** (обычно эмулятор с образом Google Play/стандартным образом — подходит; некоторые лёгкие образы без полного Keystore могут пропускать/падать в тестах, завязанных на `EncryptedSharedPreferences`).

1. Подключите устройство или запустите эмулятор, проверьте `adb devices`.
2. Запуск всех instrumented-тестов модуля `app`:

```bash
./gradlew :app:connectedDebugAndroidTest --offline \
  -Pandroid.aapt2FromMavenOverride=/usr/lib/android-sdk/build-tools/debian/aapt2
```

3. Отчёты Gradle/AndroidX появляются в стандартных каталогах сборки (`app/build/reports/...`, `app/build/outputs/...`). Для таргетного класса можно использовать `--tests` с фильтром Gradle для unit-тестов; для instrumented удобнее запускать нужные классы через Android Studio или `adb shell am instrument ...` при необходимости.

**Примечание:** в некоторых CI окружениях нет `adb`/устройства — тогда `connectedDebugAndroidTest` не выполняется; локально перед PR полезно прогнать `:app:testDebugUnitTest` и хотя бы сборку `assembleDebug`.

### Переводы (i18n)

Переводы находятся в процессе. **Критичные строки** (безопасное хранилище/ошибки, сетевой статус, синхронизация и часть обмена/споров) по возможности покрыты; для остальных локалей могут отсутствовать переводы — lint может показывать `MissingTranslation` (не блокер сборки по умолчанию в текущей конфигурации, но желательно сокращать).

> **Дисклеймер:** TRG — это утилитарный токен для доступа к функциям приложения. Это не инвестиционное предложение и не ценная бумага.
