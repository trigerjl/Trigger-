# Triger POC: подключение и DNS

## Симптомы

В Logcat видны ошибки:

```text
No addressing information available
Failed to resolve TXT record
```

Это значит, что Iroh не смог получить адрес пира через DNS/Pkarr.
Сам узел при этом может быть запущен нормально.

## Private DNS на Android

Android может использовать Private DNS (DNS-over-TLS), который не резолвит
TXT-записи, нужные Iroh/Pkarr.

Если приложение не подключается:

1. Откройте **Настройки → Сеть и интернет → Private DNS**
   (на некоторых прошивках: **Настройки → Подключения → Другие настройки
   подключения → Private DNS**).
2. Выберите **Выкл.** / **Off**.
3. Перезапустите Triger POC.
4. Повторите подключение к пиру.

После проверки Private DNS можно включить обратно.

## Что ещё проверить

- Убедитесь, что интернет действительно работает и не включён VPN,
  блокирующий DNS/relay-трафик.
- Подключение к новому пиру может занимать несколько секунд: приложению нужно
  опубликовать свою Pkarr-запись и дождаться записи пира.
- Если DNS/Pkarr недоступен, приложение попробует fallback через известный
  home relay. Для этого должен быть установлен relay-контакт с пиром.
- На мобильном интернете (4G) Iroh не перечисляет всех узлов сети. Нужен
  известный Endpoint ID, контакт из адресной книги или seed-узел.

## Peer discovery: Gossip + PEX через `triger/1`

Endpoint объявляет `triger/1`, `/iroh-gossip/1` и `/iroh/topic-discovery/v2`.
Чат и PEX идут только через `triger/1`. Входящие gossip/topic соединения
принимаются в accept-цикле и передаются в `GossipNode.handleConnection()`;
для этого нужна `libiroh_ffi.so`, собранная с патчем
`patches/iroh-ffi-gossip-handle-connection.patch`. Радар дополнительно запускает
подписку на `triger-global`.

При старте приложение рассылает `PEX_ANNOUNCE` известным пирам из кэша, базы
чатов и списка `pex_bootstrap_peers`; при открытии чата подключает найденных
пиров через `triger/1`.

Проверьте в Logcat:

```text
Iroh: registered ALPNs = 3 (chat + gossip + topic-discovery)
IrohDebug: passing gossip connection to native router
IrohDebug: GossipNode spawned; gossip/topic ALPNs advertised by endpoint
TopicDiscovery: subscribed to triger-global
Radar: Radar started on topic: triger-global
TopicDiscovery: event loop started
Radar: Topic event received: NeighborUp
TopicDiscovery: NeighborUp ...
PEX: announcing to N peer(s) via triger/1
Chat: connected to ... via triger/1
```

Если `NoApplicationProtocol` возникает при chat dial — проверьте, что обе
стороны используют `triger/1`. Relay не меняет ALPN: он только передаёт
зашифрованный TLS-трафик.

## Диагностика через Logcat

```bash
adb logcat -s IrohNode P2PNode IrohDebug Radar MainActivity
```

Полезные сообщения:

```text
Waiting for discovery...
Relay: reserved slot on ...
Relay: fallback relay = ...
Addr cache: ...
Fallback: using home relay ...
mDNS: found peer ...
Dial: trying to connect to ...
Dial failed: ...
```

Если после отключения Private DNS всё равно есть `No addressing information`,
пришлите фрагмент Logcat с этими строками.

## Сборка в среде без AAPT2 из Maven

Если Gradle не может скачать AAPT2, используйте системный бинарник:

```bash
./gradlew --offline \
  -Pandroid.aapt2FromMavenOverride=/usr/lib/android-sdk/build-tools/debian/aapt2 \
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

## `node --check server.js` падает с GLIBC

Ошибка вида `GLIBC_2.28 not found` означает несовместимость локального `node`
с системной libc. Это не ошибка `server.js`. Проверку синтаксиса можно запустить
в окружении с совместимым Node.js 18+.

## Release-подпись

Не коммитьте keystore. Настройте `local-signing.properties` или env:
`TRIGER_STORE_FILE`, `TRIGER_STORE_PASSWORD`, `TRIGER_KEY_ALIAS`,
`TRIGER_KEY_PASSWORD`. Если подпись не настроена, release-сборка будет собрана
без подписи и не установится на устройство.
