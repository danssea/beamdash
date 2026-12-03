"""
Генератор телеметрии для проверки панели без игры.

Шлёт в relay точно такой же пакет OutGauge (96 байт), какой шлёт BeamNG,
но с заданными значениями. Нужен, чтобы проверить вёрстку панели, не садясь
за руль, и чтобы ловить поломки парсера.

Запуск:  python test-telemetry.py
Остановить: Ctrl+C

Пока игра запущена, она тоже шлёт на 4444 — тогда картинка будет дёргаться.
Для чистой проверки закрой игру.
"""

import math
import socket
import struct
import sys
import time

TARGET_IP = "127.0.0.1"
TARGET_PORT = 4444
RATE_HZ = 60

# Значения из скриншота приборки BeamNG, который он присылал.
# Меняй тут, чтобы посмотреть, как панель ведёт себя на других числах.
GEAR_INDEX = 4        # 0=R, 1=N, 2=первая, 3=вторая, 4=третья
SPEED_KMH = 114.0
RPM = 6392.0
TURBO_BAR = 0.9
WATER_C = 85.0
FUEL = 0.60           # доля, 0..1
OIL_C = 90.0
OIL_PRESS = 4.0

FLAG_TURBO = 0x2000
FLAG_KM = 0x4000
FLAG_BAR = 0x8000

PACK = "<I4sHBB7fII3f16s16si"


def build_packet(phase):
    """phase 0..1 — просто чтобы числа немного шевелились, как живые."""
    wobble = math.sin(phase * 2 * math.pi)
    rpm = RPM + wobble * 220.0
    speed_ms = (SPEED_KMH + wobble * 3.0) / 3.6
    turbo = max(0.0, TURBO_BAR + wobble * 0.25)

    return struct.pack(
        PACK,
        int(time.time() * 1000) & 0xFFFFFFFF,   # time
        b"test",                                 # car
        FLAG_TURBO | FLAG_KM | FLAG_BAR,         # flags
        GEAR_INDEX,                              # gear
        0,                                       # playerId
        speed_ms,                                # speed, м/с
        rpm,                                     # rpm
        turbo,                                   # turbo, бар
        WATER_C,                                 # engineTemp, °C
        FUEL,                                    # fuel, 0..1
        OIL_PRESS,                               # oilPressure
        OIL_C,                                   # oilTemp
        0,                                       # availableLights
        0,                                       # dashLights
        0.85, 0.0, 0.0,                          # throttle, brake, clutch
        b"FUEL 60".ljust(16, b"\0"),             # display1
        b"SETTINGS".ljust(16, b"\0"),            # display2
        1,                                       # id
    )


def main():
    print("")
    print("  ПРОВЕРКА ПАНЕЛИ БЕЗ ИГРЫ")
    print("")
    print("  Отправляю в relay выдуманные данные — те же, что шлёт игра.")
    print("")
    print("  На панели должно появиться:")
    print("      передача 3, скорость около 114 км/ч, обороты около 6392,")
    print("      буст около 0.9 бар, топливо 60, вода 85, масло 90.")
    print("")
    print("  Если всё это появилось и живёт — значит relay и телефон в порядке,")
    print("  а данные не идут из игры: она просто не шлёт.")
    print("")
    print("  Закроешь это окно — проверка прекратится.")
    print("")
    print("  ВАЖНО: если игра запущена, панель будет ДЁРГАТЬСЯ — в relay идут")
    print("  два потока сразу: настоящий из игры и выдуманный отсюда. Это нормально.")
    print("  Для чистой проверки закрой игру, либо просто смотри на значения:")
    print("  выдуманные всегда одинаковые (3 передача, 114 км/ч, 60 топливо).")
    print("")

    packet = build_packet(0.0)
    print("Размер пакета: %d байт (должно быть 96)" % len(packet))
    if len(packet) != 96:
        print("ОШИБКА: размер не 96 — структура не совпадает с BeamNG!")
        sys.exit(1)

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    addr = (TARGET_IP, TARGET_PORT)

    print("Шлю на %s:%d со скоростью %d Гц" % (TARGET_IP, TARGET_PORT, RATE_HZ))
    print("Передача %d, скорость %.0f км/ч, обороты %.0f, буст %.1f бар"
          % (GEAR_INDEX - 1, SPEED_KMH, RPM, TURBO_BAR))
    print("Ctrl+C — остановить")
    print("")

    period = 1.0 / RATE_HZ
    start = time.time()
    sent = 0

    try:
        while True:
            elapsed = time.time() - start
            sock.sendto(build_packet((elapsed * 0.4) % 1.0), addr)
            sent += 1
            if sent % (RATE_HZ * 5) == 0:
                print("  отправлено %d пакетов" % sent, flush=True)
            time.sleep(period)
    except KeyboardInterrupt:
        print("")
        print("Остановлено, всего отправлено %d пакетов" % sent)


if __name__ == "__main__":
    main()
