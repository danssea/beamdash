# BeamDash

Панель приборов **BeamNG.drive** на телефоне: обороты, передача, скорость, буст, топливо, вода и масло.

**[Скачать APK](https://github.com/danssea/beamdash/releases/latest)** — последняя сборка, ставится на Android 6.0 и выше.

## Как это устроено

```
BeamNG  --UDP:4444-->  relay на ПК  --TCP:4445-->  телефон
```

Relay нужен потому, что игра отдаёт телеметрию только по UDP, а через USB-кабель (adb) пробрасывается только TCP. Если телефон подключён кабелем — данные идут по нему, иначе по Wi-Fi.

| Часть | Что делает |
|---|---|
| `app/` | Android-приложение: приём телеметрии и отрисовка панели |
| `relay/relay.py` | принимает UDP от игры и раздаёт по TCP |
| `tools/` | тестовая отправка телеметрии |
| `BeamDash.bat` | поднимает всё одной кнопкой |

## Запуск

1. В игре: **Options → Other → Protocols → OutGauge UDP** — включить, адрес `127.0.0.1`, порт `4444`.
2. Двойной клик по **`BeamDash.bat`** — он пробросит кабель, если телефон подключён, и запустит relay.
3. Открыть BeamDash на телефоне. Адрес вводить не нужно, стоит `auto`.

Окно relay закрывать нельзя, пока играешь — свернуть можно.

Подробности и разбор проблем — в [`КАК-ЗАПУСКАТЬ.txt`](КАК-ЗАПУСКАТЬ.txt).

## Сборка приложения

Проект на Gradle, `compileSdk 34`, `minSdk 23`. Собрать можно в Android Studio или установленным Gradle:

```bash
gradle assembleDebug
```

`gradlew` в репозитории нет — используется системный Gradle.

## Что поправить под свою машину

В `BeamDash.bat` зашиты пути к Python и adb:

```bat
set PY=C:\Users\pk\...\python.exe
"F:\sdk\platform-tools\adb.exe" reverse tcp:4445 tcp:4445
```

Замени на свои — иначе relay не запустится.

## Структура

```
app/src/main/java/com/sol/beamdash/   код приложения
app/src/main/res/                     ресурсы
relay/relay.py                        UDP -> TCP
tools/test-telemetry.py               проверка без игры
BeamDash.bat                          запуск одной кнопкой
```

## Ссылки

- Telegram-канал: [@dsanetwork](https://t.me/dsanetwork)
- Telegram-бот: [@DSA_network_bot](https://t.me/DSA_network_bot)
- Лицензия: [MIT](LICENSE) — используй, меняй, распространяй.
