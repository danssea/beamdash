"""
BeamDash relay — мост между BeamNG.drive и телефоном.

Зачем нужен: BeamNG умеет отдавать телеметрию только по UDP, а по USB-кабелю
через adb можно пробросить только TCP. Этот скрипт принимает UDP от игры и
раздаёт то же самое по TCP всем подключённым телефонам.

Как работает:
    BeamNG --UDP:4444--> relay --TCP:4445--> телефон

Запуск: двойной клик по start-relay.bat
Остановить: закрыть окно или Ctrl+C
"""

import os
import select
import socket
import struct
import subprocess
import sys
import threading
import time

UDP_PORT = 4444
TCP_PORT = 4445
DISCOVERY_PORT = 4446

ADB = r"F:\sdk\platform-tools\adb.exe"

ASK = b"BEAMDASH?"
ANSWER = b"BEAMDASH!"

# чтобы не спамить лог ответами на поиск
last_discovery_log = {}
cable_state = {"ok": None, "tries": 0}

clients = []
clients_lock = threading.Lock()

stop_flag = threading.Event()

stats = {"packets": 0, "last_print": 0.0, "last_packet_at": 0.0,
         "last_silence_log": 0.0, "sizes": {}, "warned": set()}


def log(msg):
    print(msg, flush=True)


def describe(data):
    """Короткое описание пакета — чтобы в логе было видно, ЧТО приходит."""
    try:
        if len(data) < 40:
            return "короткий пакет, всего %d байт" % len(data)
        gear = data[10]
        speed, rpm, turbo, etemp, fuel, op, otemp = struct.unpack_from("<7f", data, 12)
        return ("%d байт | передача=%d | %.1f км/ч | обороты=%.0f | буст=%.2f | "
                "вода=%.0f | топливо=%.0f | масло=%.0f"
                % (len(data), gear, speed * 3.6, rpm, turbo, etemp, fuel * 100, otemp))
    except Exception as e:
        return "не разобрал: %s" % e


def broadcast(frame):
    """Разослать готовый кадр всем подключённым клиентам."""
    with clients_lock:
        if not clients:
            return
        dead = []
        for c in clients:
            try:
                c.sendall(frame)
            except Exception:
                dead.append(c)
        for c in dead:
            clients.remove(c)
            try:
                c.close()
            except Exception:
                pass
            log("  клиент отключился, осталось: %d" % len(clients))


def tcp_server():
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        srv.bind(("0.0.0.0", TCP_PORT))
    except OSError as e:
        log("НЕ УДАЛОСЬ занять TCP-порт %d: %s" % (TCP_PORT, e))
        log("Скорее всего relay уже запущен в другом окне.")
        return
    srv.listen(8)
    log("TCP-сервер слушает порт %d (для телефона)" % TCP_PORT)

    while not stop_flag.is_set():
        try:
            srv.settimeout(1.0)
            conn, addr = srv.accept()
        except socket.timeout:
            continue
        except OSError:
            break

        try:
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            conn.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
        except Exception:
            pass

        with clients_lock:
            clients.append(conn)
        log("Телефон подключился: %s  (всего клиентов: %d)"
            % (addr[0], len(clients)))

    try:
        srv.close()
    except Exception:
        pass


def discovery_server():
    """
    Отвечает на поиск от телефона. Телефон шлёт broadcast "BEAMDASH?",
    relay отвечает "BEAMDASH!" + номер TCP-порта. Благодаря этому в
    приложении не надо вручную вписывать IP компьютера.
    """
    d = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    d.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        d.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    except Exception:
        pass
    try:
        d.bind(("0.0.0.0", DISCOVERY_PORT))
    except OSError as e:
        log("НЕ УДАЛОСЬ занять порт поиска %d: %s" % (DISCOVERY_PORT, e))
        return
    log("Отвечаю на поиск телефона (порт %d)" % DISCOVERY_PORT)

    while not stop_flag.is_set():
        try:
            d.settimeout(1.0)
            data, addr = d.recvfrom(256)
        except socket.timeout:
            continue
        except OSError:
            break
        if data.strip() == ASK:
            payload = ANSWER + struct.pack(">H", TCP_PORT)

            src = pick_source_for(addr[0])
            sent_from = src

            if src:
                # отвечаем с правильного интерфейса, а не как решит Windows
                try:
                    t = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                    try:
                        t.bind((src, 0))
                        t.sendto(payload, addr)
                    finally:
                        t.close()
                except Exception:
                    d.sendto(payload, addr)
                    sent_from = "как получилось"
            else:
                d.sendto(payload, addr)
                sent_from = "не нашёл свой адрес в той же сети"

            now = time.time()
            last = last_discovery_log.get(addr[0], 0)
            if now - last > 30:
                last_discovery_log[addr[0]] = now
                log("  телефон %s ищет relay — отвечаю с %s" % (addr[0], sent_from))


def udp_server():
    u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    u.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        u.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    except Exception:
        pass
    try:
        u.bind(("0.0.0.0", UDP_PORT))
    except OSError as e:
        log("НЕ УДАЛОСЬ занять UDP-порт %d: %s" % (UDP_PORT, e))
        return
    log("UDP-приёмник слушает порт %d (сюда шлёт BeamNG)" % UDP_PORT)

    while not stop_flag.is_set():
        try:
            u.settimeout(1.0)
            data, addr = u.recvfrom(2048)
        except socket.timeout:
            continue
        except OSError:
            break

        if not data:
            continue

        # Кадр = 2 байта длины (big-endian) + сам пакет.
        # Так телефон точно знает, где заканчивается один пакет.
        frame = struct.pack(">H", len(data)) + data
        broadcast(frame)

        # Следим за размерами пакетов. Если размеров вдруг стало больше одного,
        # значит на этот же порт шлёт кто-то ещё — и панель будет показывать чушь.
        size = len(data)
        if size not in stats["sizes"]:
            stats["sizes"][size] = 0
            if size not in stats["warned"]:
                stats["warned"].add(size)
                if len(stats["sizes"]) > 1:
                    log("")
                    log("  !!! ВНИМАНИЕ: пришёл пакет другого размера — %d байт." % size)
                    log("      Уже видел размеры: %s" % sorted(stats["sizes"]))
                    log("      Значит в игре включён ЛИШНИЙ протокол, и он шлёт сюда же.")
                    log("      Проверь: Options -> Other -> Protocols.")
                    log("      Должен быть включён ТОЛЬКО OutGauge, остальные выключены.")
                    log("")
        stats["sizes"][size] += 1

        stats["packets"] += 1
        stats["last_packet_at"] = time.time()
        now = time.time()
        if now - stats["last_print"] >= 2.0:
            stats["last_print"] = now
            with clients_lock:
                n = len(clients)
            log("  пакетов: %-7d клиентов: %d | %s" % (stats["packets"], n, describe(data)))


def prune_clients():
    """
    Закрывает соединения, которые телефон уже закрыл.

    Без этого они копятся в состоянии CLOSE_WAIT: узнать об обрыве можно только
    при попытке отправки, а когда игра на паузе — отправлять нечего.
    """
    with clients_lock:
        if not clients:
            return
        dead = []
        for c in clients:
            try:
                r, _, _ = select.select([c], [], [], 0)
                if r:
                    if c.recv(1, socket.MSG_PEEK) == b"":
                        dead.append(c)
            except Exception:
                dead.append(c)
        for c in dead:
            clients.remove(c)
            try:
                c.close()
            except Exception:
                pass
        if dead:
            log("  убрал отключившихся: %d, осталось: %d" % (len(dead), len(clients)))


def ensure_cable_link():
    """
    Поднимает проброс кабеля: телефон 127.0.0.1:4445 -> ПК 127.0.0.1:4445.

    Зачем это здесь, а не только в .bat: лаунчер делает проброс один раз при
    запуске. Если воткнуть провод позже, проброс не появится, и телефон не
    найдёт relay по кабелю. Поэтому повторяем сами — но только пока к relay
    никто не подключён, то есть когда это действительно нужно.
    """
    if not os.path.exists(ADB):
        return False
    try:
        r = subprocess.run(
            [ADB, "reverse", "tcp:%d" % TCP_PORT, "tcp:%d" % TCP_PORT],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=6,
        )
        return r.returncode == 0
    except Exception:
        return False


def same_slash24(a, b):
    """Считаем, что адреса в одной сети, если совпадают первые три числа."""
    try:
        return a.rsplit(".", 1)[0] == b.rsplit(".", 1)[0]
    except Exception:
        return False


def pick_source_for(peer_ip):
    """
    Выбирает локальный адрес, который в одной сети с собеседником.

    Зачем: когда сокет привязан к 0.0.0.0, Windows сам решает, с какого
    адреса отправить ответ, и на машине с виртуальными адаптерами (Hyper-V,
    WSL, VirtualBox) он часто берёт НЕ тот. Телефон получает ответ с
    недостижимого адреса и не может подключиться. Поэтому адрес выбираем сами.
    """
    for ip in local_ips():
        if same_slash24(ip, peer_ip):
            return ip
    return None


def local_ips():
    """Все IPv4-адреса этой машины — чтобы было видно, какой вписывать вручную."""
    out = []
    try:
        host = socket.gethostname()
        for info in socket.getaddrinfo(host, None, socket.AF_INET):
            ip = info[4][0]
            if ip and not ip.startswith("127.") and ip not in out:
                out.append(ip)
    except Exception:
        pass
    return out


def main():
    log("")
    log("=== BeamDash relay ===")
    log("")
    log("Что сделать один раз в игре:")
    log("  Options -> Other -> Protocols -> OutGauge UDP: включить")
    log("  Address: 127.0.0.1    Port: %d" % UDP_PORT)
    log("")
    ips = local_ips()
    if ips:
        log("IP этой машины в сети: %s" % ", ".join(ips))
    log("Телефону вручную вписывать ничего не надо — он находит relay сам.")
    log("")

    t_udp = threading.Thread(target=udp_server, name="udp", daemon=True)
    t_tcp = threading.Thread(target=tcp_server, name="tcp", daemon=True)
    t_dis = threading.Thread(target=discovery_server, name="discovery", daemon=True)
    t_udp.start()
    t_tcp.start()
    t_dis.start()

    log("Жду данные от игры... (закрой окно, чтобы остановить)")
    log("")

    stats["last_packet_at"] = time.time()

    try:
        while t_udp.is_alive() and t_tcp.is_alive():
            prune_clients()

            # если пакетов давно нет — прямо скажем об этом, чтобы не гадать
            now = time.time()
            if (now - stats["last_packet_at"] > 3.0
                    and now - stats["last_silence_log"] > 6.0):
                stats["last_silence_log"] = now
                log("  тишина: игра не шлёт уже %.0f сек" % (now - stats["last_packet_at"]))

            with clients_lock:
                n = len(clients)

            if n > 0:
                # кто-то уже подключён — кабельный проброс сейчас не нужен
                cable_state["ok"] = True
                cable_state["tries"] = 0
            else:
                cable_state["tries"] += 1
                if cable_state["tries"] % 5 == 1:
                    ok = ensure_cable_link()
                    if ok and cable_state["ok"] is not True:
                        log("Проброс кабеля поднят — можно подключаться и по проводу")
                    cable_state["ok"] = ok

            time.sleep(1.0)
    except KeyboardInterrupt:
        pass

    stop_flag.set()
    log("Остановлено.")



if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        log("ОШИБКА: %s" % exc)
        sys.exit(1)
