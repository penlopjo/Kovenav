#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
KoveNav · cliente en vivo del frame de la TFT (herramienta de banco).

Recibe por TCP los frames PNG que la build de debug manda (`TftFrameStream`, arrancada con
`DEBUG_TFT_STREAM`) y los pinta en una ventana, para ver la imagen que llevaría la TFT **sin la
pantalla de la moto**.

Uso (por USB):
  1. En el PC:    adb forward tcp:9010 tcp:9010
  2. En el móvil: adb shell am broadcast -a es.penlopjo.kovenav.DEBUG_TFT_STREAM --ei port 9010
  3. En el PC:    python tools/tft-stream-client.py [puerto]

Protocolo de cable: por frame, una longitud entera de 4 bytes (big-endian) seguida de los bytes del
PNG. Sin dependencias externas: tkinter (Tk 8.6) decodifica PNG de forma nativa.

La ventana también **manda**: la fila de botones (▲ ▼ ● ◀ ▶) inyecta la tecla del anillo por la
puerta de banco `DEBUG_TFT_RINGKEY` (la misma puerta del mando, así el modo y la propiedad de la
cámara mandan igual). Sin manillar en el banco es la única forma de pulsar el anillo de la TFT;
para eso hace adb en el PC (`--adb <ruta>`, `--serial <serie>` si hay dos dispositivos).
"""
import os
import queue
import socket
import struct
import subprocess
import sys
import threading
import time
import tkinter as tk

HOST = "127.0.0.1"
DEFAULT_PORT = 9010
PKG = "es.penlopjo.kovenav"
RECV = PKG + "/.debug.TftDebugReceiver"
RING_ACTION = PKG + ".DEBUG_TFT_RINGKEY"


def default_adb():
    base = os.environ.get("LOCALAPPDATA", "")
    return os.path.join(base, "Android", "Sdk", "platform-tools", "adb.exe")


def default_serial(adb):
    """El único dispositivo real: el emulador no pinta la TFT del banco."""
    try:
        out = subprocess.run([adb, "devices"], capture_output=True, text=True,
                             timeout=5).stdout
    except OSError:
        return ""
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) == 2 and parts[1] == "device" and not parts[0].startswith("emulator-"):
            return parts[0]
    return ""


def main():
    port = DEFAULT_PORT
    adb_path = default_adb()
    serial = ""
    i = 1
    while i < len(sys.argv):
        a = sys.argv[i]
        if a == "--adb" and i + 1 < len(sys.argv):
            adb_path = sys.argv[i + 1]
            i += 2
            continue
        if a == "--serial" and i + 1 < len(sys.argv):
            serial = sys.argv[i + 1]
            i += 2
            continue
        port = int(a)
        i += 1
    if not serial:
        serial = default_serial(adb_path)
    q = queue.Queue(maxsize=2)
    # El hilo de trabajo sólo muta este diccionario; tkinter (no thread-safe) lo dueño sólo del
    # hilo principal, que lee `status` y lo pinta.
    state = {"status": "conectando…", "sock": None}
    closing = {"v": False}
    perf = {"last": time.time(), "win": [], "frames": 0}

    def put(data):
        """Deja siempre el frame más reciente: si la cola va llena, descarta el viejo."""
        try:
            q.put_nowait(data)
        except queue.Full:
            try:
                q.get_nowait()
                q.put_nowait(data)
            except queue.Empty:
                pass

    def worker():
        """Conecta, recibe frames y reintenta. Nunca toca tkinter."""
        while not closing["v"]:
            sock = None
            try:
                sock = socket.create_connection((HOST, port), timeout=8)
                state["sock"] = sock
                state["status"] = "conectado · %s:%d" % (HOST, port)
                f = sock.makefile("rb")
                while not closing["v"]:
                    head = f.read(4)
                    if len(head) < 4:
                        break
                    (ln,) = struct.unpack(">I", head)
                    data = f.read(ln)
                    if len(data) < ln:
                        break
                    put(data)
            except OSError:
                pass
            finally:
                try:
                    if sock is not None:
                        sock.close()
                except OSError:
                    pass
                state["sock"] = None
            if closing["v"]:
                break
            state["status"] = "sin stream en %s:%d · reintentando en 2 s…" % (HOST, port)
            for _ in range(20):  # sleeps en trozos para notar el cierre pronto
                if closing["v"]:
                    break
                time.sleep(0.1)

    root = tk.Tk()
    root.title("KoveNav · frame TFT")
    status_var = tk.StringVar(value=state["status"])
    tk.Label(root, textvariable=status_var, anchor="w", padx=6, pady=2).pack(fill="x")

    def send(key):
        """La tecla sale por la puerta del mando del banco: el modo y la propiedad mandan."""
        if not serial:
            status_var.set("sin serial: conecta el móvil o pasa --serial")
            return
        # La ventana es el monitor de la TFT: sus botones mandan con la tecla el foco `tft` y el
        # modo mapa(zoom), porque con el menú del móvil en frente los modos de mapa no viven y
        # ▲▼ moverían el foco del menú en vez de la cámara de la TFT.
        cmd = [adb_path, "-s", serial, "shell", "am", "broadcast", "-n", RECV,
               "-a", RING_ACTION, "--es", "key", key, "--es", "mode", "map-zoom",
               "--es", "focus", "tft"]
        try:
            subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            status_var.set("tecla %s mandada al anillo (la puerta del mando manda)" % key)
        except OSError as e:
            status_var.set("no se pudo mandar la tecla: %s" % e)

    row = tk.Frame(root)
    row.pack(fill="x")
    for word, text in (("up", "▲ zoom +"), ("down", "▼ zoom −"), ("center", "● centrar"),
                       ("left", "◀"), ("right", "▶")):
        tk.Button(row, text=text, command=lambda w=word: send(w)).pack(side="left", padx=2)

    label = tk.Label(root, bg="#101418")
    label.pack()

    def update():
        status_var.set(state["status"])
        try:
            data = q.get_nowait()
        except queue.Empty:
            data = None
        if data is not None:
            try:
                photo = tk.PhotoImage(data=data)
            except tk.TclError:
                photo = None
            if photo is not None:
                label.configure(image=photo)
                label.image = photo  # sin la referencia, tkinter lo recoge y aparece en negro
                now = time.time()
                dt = now - perf["last"]
                perf["last"] = now
                if dt > 0:
                    perf["win"].append(1.0 / dt)
                    if len(perf["win"]) > 30:
                        perf["win"].pop(0)
                perf["frames"] += 1
                avg = sum(perf["win"]) / len(perf["win"]) if perf["win"] else 0.0
                root.title("KoveNav · frame TFT · %dx%d · %.1f fps · %d frames"
                           % (photo.width(), photo.height(), avg, perf["frames"]))
        root.after(15, update)

    def on_close():
        closing["v"] = True
        try:
            if state["sock"] is not None:
                state["sock"].close()
        except OSError:
            pass
        root.destroy()

    threading.Thread(target=worker, daemon=True).start()
    root.protocol("WM_DELETE_WINDOW", on_close)
    root.after(15, update)
    root.mainloop()


if __name__ == "__main__":
    main()