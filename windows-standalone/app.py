"""Hebrew Reader: tray app, hotkey, playback and settings window."""
import ctypes, queue, sys, threading, time, traceback
from concurrent.futures import ThreadPoolExecutor
import engine, ocr
from engine import cfg

if sys.stdout is None:      # windowed exe: libraries still print
    sys.stdout = sys.stderr = open(engine.BASE / "reader.log", "a", encoding="utf-8")

import tkinter as tk
from tkinter import ttk, filedialog, messagebox
import keyboard, pyperclip, pystray, sounddevice as sd
from PIL import Image, ImageDraw

pool = ThreadPoolExecutor(1)        # all model work happens on one thread
ui_queue = queue.Queue()

class Reader:
    """Stage 2 (screen OCR) only needs to call start(text)."""
    def __init__(self):
        self.text, self.parts, self.index, self.pos = "", [], 0, 0
        self.stop_flag, self.thread = threading.Event(), None
        self.sounding = threading.Event()

    def stop(self):
        playing = bool(self.thread and self.thread.is_alive())
        self.stop_flag.set()
        if playing:
            self.thread.join()
        return playing

    def start(self, text):
        self.stop()
        self.text, self.parts, self.index, self.pos = text, engine.chunks(text), 0, 0
        self.resume()

    def resume(self):
        self.stop()
        if self.index >= len(self.parts):       # finished: replay from the top
            self.index = self.pos = 0
        self.stop_flag = threading.Event()
        self.sounding.clear()
        self.thread = threading.Thread(target=self.run, args=(self.stop_flag,), daemon=True)
        self.thread.start()

    def run(self, stop):
        try:
            ahead = {}
            with sd.OutputStream(samplerate=engine.RATE, channels=1, dtype="float32") as out:
                while self.index < len(self.parts) and not stop.is_set():
                    for i in (self.index, self.index + 1):
                        if i < len(self.parts) and (i not in ahead or ahead[i][0] != engine.version):
                            ahead[i] = engine.version, pool.submit(engine.synthesize, self.parts[i])
                    version, job = ahead[self.index]
                    newer = None
                    while not job.done():
                        if stop.wait(0.05):
                            return
                    audio = job.result()
                    while self.pos < len(audio):
                        if stop.is_set():
                            self.pos = max(0, self.pos - engine.RATE // 4)  # small overlap on resume
                            return
                        # a slider or voice changed: redo this chunk, keep playing meanwhile
                        if newer is None and version != engine.version:
                            version = engine.version
                            newer = pool.submit(engine.synthesize, self.parts[self.index])
                        if newer and newer.done():
                            new, newer = newer.result(), None
                            self.pos = self.pos * len(new) // len(audio)    # same place in the text
                            audio = new
                            continue
                        out.write(audio[self.pos:self.pos + 1024])
                        self.sounding.set()
                        self.pos += 1024
                    self.index, self.pos = self.index + 1, 0
        except Exception as e:
            traceback.print_exc()
            ui_queue.put(lambda m=str(e): messagebox.showerror("Hebrew Reader", m))

reader = Reader()
busy = threading.Lock()
last_selection = ""     # kept apart from reader.text, which may come from OCR or the Speak tab
ocr_stage = None        # None, "preparing", "selecting" or "working"
held = set()

def once_per_press(key, action):
    """A held hotkey auto-repeats: run the action once, until the keys are let go."""
    def release():
        end = time.time() + 10
        while time.time() < end and keyboard.is_pressed(cfg[key]):
            time.sleep(0.03)
        held.discard(key)

    def fire():
        if key not in held:
            held.add(key)
            threading.Thread(target=release, daemon=True).start()
            action()
    return fire

def selected_text():
    """Copy the selection, then restore the clipboard text. Empty string if nothing was copied."""
    user32 = ctypes.windll.user32
    for _ in range(100):                # wait until the hotkey is released
        if not any(keyboard.is_pressed(k) for k in ("ctrl", "alt", "shift", "windows")):
            break
        time.sleep(0.02)
    old, seq = pyperclip.paste(), user32.GetClipboardSequenceNumber()
    name = ctypes.create_unicode_buffer(128)
    user32.GetClassNameW(user32.GetForegroundWindow(), name, 128)
    terminal = name.value in ("ConsoleWindowClass", "CASCADIA_HOSTING_WINDOW_CLASS")
    keyboard.send("ctrl+insert" if terminal else "ctrl+c")   # Ctrl+C would interrupt a terminal
    for _ in range(25):
        time.sleep(0.02)
        if user32.GetClipboardSequenceNumber() != seq:
            time.sleep(0.05)
            text = pyperclip.paste()
            if old:
                pyperclip.copy(old)
            return text.strip()
    return ""

def toggle():
    global last_selection
    if ocr_stage:           # during a capture or OCR, this hotkey only cancels
        return ui_queue.put(lambda: app.cancel_ocr())
    if not busy.acquire(blocking=False):
        return
    try:
        was_playing = reader.stop()
        text = selected_text()
        if text and text != last_selection:
            last_selection = text
            reader.start(text)
        elif not was_playing and reader.text:
            reader.resume()
    finally:
        busy.release()

class Spinner(tk.Toplevel):
    """Turning arc beside the mouse pointer. Parked off screen when idle, so showing it never moves the focus."""
    def __init__(self, root):
        super().__init__(root)
        self.overrideredirect(True)
        self.geometry("36x36+-32000+-32000")
        self.attributes("-topmost", True)
        self.attributes("-transparentcolor", "#010203")
        c = self.canvas = tk.Canvas(self, width=36, height=36, bg="#010203", highlightthickness=0)
        c.pack()
        c.create_oval(5, 5, 31, 31, outline="#ffffff", width=7)
        self.arc = c.create_arc(5, 5, 31, 31, style="arc", outline="#2980b9", width=5, extent=100)
        self.update_idletasks()
        user32, hwnd = ctypes.windll.user32, int(self.wm_frame(), 16)
        # extended style: no activate, tool window, click-through, layered
        user32.SetWindowLongW(hwnd, -20, user32.GetWindowLongW(hwnd, -20) | 0x08000000 | 0x80 | 0x20 | 0x80000)
        self.angle, self.timer = 0, None

    def show(self):
        if self.timer is None:
            self.turn()

    def turn(self):
        self.angle = (self.angle - 18) % 360
        self.canvas.itemconfigure(self.arc, start=self.angle)
        x, y = self.winfo_pointerxy()
        self.geometry(f"+{x + 18}+{y + 18}")
        self.timer = self.after(30, self.turn)

    def hide(self):
        if self.timer is not None:
            self.after_cancel(self.timer)
            self.timer = None
            self.geometry("+-32000+-32000")

class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Hebrew Reader")
        self.geometry("560x660")
        self.status = tk.StringVar(value="Ready")
        ttk.Label(self, textvariable=self.status).pack(side="bottom", anchor="w", padx=8, pady=4)
        tabs = ttk.Notebook(self)
        tabs.pack(fill="both", expand=True)
        speak, voice, setup = (ttk.Frame(tabs, padding=10) for _ in range(3))
        for frame, label in ((speak, "Speak"), (voice, "Voice"), (setup, "Setup")):
            tabs.add(frame, text=label)

        self.box = tk.Text(speak, wrap="word", height=12, font=("Segoe UI", 12))
        self.box.pack(fill="both", expand=True)
        for label, fn in (("Speak", lambda: (self.cancel_ocr(), reader.start(self.input()))),
                          ("Stop", lambda: (self.cancel_ocr(), reader.stop())),
                          ("Resume", lambda: (self.cancel_ocr(), reader.text and reader.resume())),
                          ("Show phonemes (Hebrew)", self.show_phonemes)):
            ttk.Button(speak, text=label, command=fn).pack(side="left", pady=6, padx=2)

        for key, label, lo, hi in (("he_speed", "Hebrew speed", .5, 2), ("en_speed", "English speed", .5, 2),
                ("rate", "Extra speed", .5, 2), ("pitch", "Pitch", .5, 1.5),
                ("pause_sentence", "Pause after sentence (s)", 0, 1.5),
                ("pause_comma", "Pause after comma (s)", 0, 1), ("pause_paragraph", "Pause between paragraphs (s)", 0, 2)):
            s = tk.Scale(voice, label=label, from_=lo, to=hi, resolution=.05, orient="horizontal")
            s.set(cfg[key])
            s.configure(command=lambda v, k=key: cfg.update({k: float(v)}))
            s.bind("<ButtonRelease-1>", lambda e: engine.save())
            s.bind("<KeyRelease>", lambda e: engine.save())
            s.pack(fill="x")

        row = ttk.Frame(setup)
        row.pack(fill="x")
        ttk.Label(row, text="Read / stop hotkey").pack(side="left")
        self.entries, self.bound = {}, {}
        self.entries["hotkey"] = ttk.Entry(row, width=18)
        row2 = ttk.Frame(setup)
        row2.pack(fill="x", pady=4)
        ttk.Label(row2, text="Read screen area (OCR)").pack(side="left")
        self.entries["ocr_hotkey"] = ttk.Entry(row2, width=18)
        for key, entry in self.entries.items():
            entry.insert(0, cfg[key])
            entry.pack(side="left", padx=6)
            ttk.Button(entry.master, text="Apply",
                       command=lambda k=key: self.bind_hotkey(k)).pack(side="left")
        ttk.Button(setup, text="Download default models",
                   command=lambda: self.task(lambda: engine.download_defaults(self.say))).pack(anchor="w", pady=8)
        self.combos, self.piper_buttons = {}, []
        for lang, label in (("he", "Hebrew voice"), ("en", "English voice")):
            f = ttk.LabelFrame(setup, text=label, padding=6)
            f.pack(fill="x", pady=4)
            if lang == "en":
                row3 = ttk.Frame(f)
                row3.pack(fill="x", pady=(0, 4))
                ttk.Label(row3, text="Engine").pack(side="left")
                self.engine_box = ttk.Combobox(row3, state="readonly", values=("Piper", "Kokoro", "Windows"), width=12)
                self.engine_box.pack(side="left", padx=6)
                self.engine_box.bind("<<ComboboxSelected>>", lambda e: self.select_engine())
            c = self.combos[lang] = ttk.Combobox(f, state="readonly")
            c.pack(fill="x")
            c.bind("<<ComboboxSelected>>", lambda e, l=lang: self.select(l, self.combos[l].get()))
            for text, fn in (("Browse", self.browse), ("From URL", self.from_url),
                             ("From file", self.from_file), ("Delete", self.delete)):
                b = ttk.Button(f, text=text, command=lambda fn=fn, l=lang: fn(l))
                b.pack(side="left", pady=4)
                if lang == "en":
                    self.piper_buttons.append(b)
        self.ocr_job, self.spinner = 0, Spinner(self)
        self.refresh()
        for key in self.entries:
            self.bind_hotkey(key)
        self.protocol("WM_DELETE_WINDOW", self.withdraw)
        self.tray()
        self.poll()
        if not engine.PHONIKUD.exists():
            self.status.set("Models missing: open Setup and download them.")

    def input(self):
        return self.box.get("1.0", "end").strip()

    def say(self, msg):
        ui_queue.put(lambda: self.status.set(msg))

    def poll(self):
        while not ui_queue.empty():
            ui_queue.get()()
        self.after(100, self.poll)

    def task(self, work, done=None):
        def run():
            try:
                result = work()
                ui_queue.put(lambda: done(result) if done else self.refresh())
            except Exception as e:
                traceback.print_exc()
                self.say(f"Error: {e}")
                ui_queue.put(self.refresh)
        self.status.set("Working...")
        threading.Thread(target=run, daemon=True).start()

    def show_phonemes(self):
        text = self.input()
        self.task(lambda: pool.submit(engine.phonemes, text).result(),
                  lambda r: (self.status.set("Ready"), messagebox.showinfo("Phonemes", r)))

    def bind_hotkey(self, key):
        new = self.entries[key].get().strip().lower()
        if any(new == cfg[k] for k in self.entries if k != key):
            return messagebox.showerror("Hotkey", "The two hotkeys must be different.")
        action = once_per_press(key, (lambda: threading.Thread(target=toggle, daemon=True).start())
                                if key == "hotkey" else (lambda: ui_queue.put(self.snip)))
        try:
            handle = keyboard.add_hotkey(new, action)
        except ValueError:
            return messagebox.showerror("Hotkey", f"Not a valid hotkey: {new}")
        if key in self.bound:
            keyboard.remove_hotkey(self.bound[key])
        self.bound[key], cfg[key] = handle, new
        engine.save()

    def snip(self):
        """OCR hotkey: start a capture, or cancel the one in progress."""
        global ocr_stage
        if ocr_stage:
            return self.cancel_ocr()
        reader.stop()
        ocr_stage = "preparing"
        self.ocr_job += 1
        job = self.ocr_job

        def prepare():
            # what is highlighted now is "old": only a different selection replaces the screen text
            try:
                with busy:
                    selected = selected_text()
            except Exception:
                traceback.print_exc()
                selected = ""
            ui_queue.put(lambda: self.select_area(job, selected))
        threading.Thread(target=prepare, daemon=True).start()

    def select_area(self, job, selected):
        global ocr_stage
        if job != self.ocr_job:
            return
        ocr_stage = "selecting"
        try:
            ocr.select_region(self, lambda image: self.read_image(job, selected, image))
        except Exception as e:
            traceback.print_exc()
            self.cancel_ocr()
            self.status.set(f"Error: {e}")

    def read_image(self, job, selected, image):
        global ocr_stage
        if job != self.ocr_job:
            return
        if image is None:
            ocr_stage = None
            return self.status.set("Screen capture cancelled")
        ocr_stage = "working"
        self.spinner.show()
        self.status.set("Reading the screen...")

        def work():
            try:
                text, error = ocr.read_image(image), None
            except Exception as e:
                traceback.print_exc()
                text, error = "", e
            ui_queue.put(lambda: self.speak_capture(job, selected, text, error))
        threading.Thread(target=work, daemon=True).start()

    def speak_capture(self, job, selected, text, error):
        global last_selection
        if job != self.ocr_job:         # cancelled meanwhile
            return
        if not text:
            self.finish_ocr()
            return self.status.set(f"Error: {error}" if error else "No text found in that area.")
        last_selection = selected
        self.box.delete("1.0", "end")
        self.box.insert("1.0", text)
        reader.start(text)
        self.status.set("Preparing speech...")
        self.await_sound(job)

    def await_sound(self, job):
        if job != self.ocr_job:
            return
        if reader.sounding.is_set() or not reader.thread.is_alive():
            self.finish_ocr()
            return self.status.set("Reading screen text")
        self.after(50, lambda: self.await_sound(job))

    def finish_ocr(self):
        global ocr_stage
        ocr_stage = None
        self.spinner.hide()

    def cancel_ocr(self):
        if not ocr_stage:
            return
        self.ocr_job += 1               # whatever is still running is now ignored
        ocr.cancel_region()
        reader.stop()
        self.finish_ocr()
        self.status.set("Screen capture cancelled")

    def refresh(self):
        current = cfg["en_engine"]
        self.engine_box.configure(state="readonly")
        self.engine_box.set(current.title())
        for button in self.piper_buttons:
            button.state(["!disabled" if current == "piper" else "disabled"])
        for lang, c in self.combos.items():
            if lang == "en" and current == "kokoro":
                c["values"] = engine.kokoro_voices()
                c.set(cfg["kokoro_voice"])
            elif lang == "en" and current == "windows":
                names = list(engine.windows_voices())
                c["values"] = names
                c.set(cfg["windows_voice"] if cfg["windows_voice"] in names else (names or [""])[0])
            else:
                c["values"] = engine.installed(lang)
                c.set(cfg[f"{lang}_voice"])

    def select_engine(self):
        name = self.engine_box.get().lower()
        def use(_=None):
            cfg["en_engine"] = name
            engine.save()
            self.refresh()
            self.status.set(f"English engine: {name.title()}")
        if name == "windows" and not engine.windows_voices():
            self.refresh()
            self.status.set("No English Windows voices found (see reader.log)")
        elif name == "kokoro" and not engine.kokoro_ready():
            self.engine_box.configure(state="disabled")     # no second download meanwhile
            self.task(lambda: engine.download_kokoro(self.say), use)
        else:
            use()

    def select(self, lang, name):
        key = f"{lang}_voice"
        if lang == "en" and cfg["en_engine"] != "piper":
            key = f"{cfg['en_engine']}_voice"
        cfg[key] = name
        engine.save()
        self.refresh()
        self.status.set(f"Using {name}")

    def fetch(self, lang, model, config):
        self.task(lambda: engine.add_voice(lang, model, config), lambda name: self.added(lang, name))

    def added(self, lang, name):
        cfg[f"{lang}_voice"] = name
        engine.save()
        self.refresh()
        self.status.set(f"Added {name}")

    def browse(self, lang):
        def show(voices):
            self.status.set(f"{len(voices)} voices. Double-click to download and use.")
            win = tk.Toplevel(self)
            query = tk.StringVar()
            ttk.Entry(win, textvariable=query).pack(fill="x")
            lb = tk.Listbox(win, width=60, height=20)
            lb.pack(fill="both", expand=True)
            shown = []
            def fill(*_):
                shown[:] = [v for v in voices if query.get().lower() in v[0].lower()]
                lb.delete(0, "end")
                lb.insert("end", *[v[0] for v in shown])
            def pick(_):
                if lb.curselection():
                    v = shown[lb.curselection()[0]]
                    win.destroy()
                    self.fetch(lang, v[1], v[2])
            query.trace_add("write", fill)
            lb.bind("<Double-Button-1>", pick)
            fill()
        self.task(lambda: engine.catalog(lang), show)

    def from_url(self, lang):
        from tkinter.simpledialog import askstring
        url = askstring("Voice URL", "Link to a Piper .onnx file (config = same link + .json):")
        if url:
            self.fetch(lang, url.strip(), url.strip() + ".json")

    def from_file(self, lang):
        model = filedialog.askopenfilename(title="Voice model", filetypes=[("ONNX", "*.onnx")])
        config = model and filedialog.askopenfilename(title="Voice config", filetypes=[("JSON", "*.json")])
        if config:
            self.fetch(lang, model, config)

    def delete(self, lang):
        others = [v for v in engine.installed(lang) if v != cfg[f"{lang}_voice"]]
        if not others:
            return messagebox.showinfo("Delete", "Only the voice in use is installed.")
        from tkinter.simpledialog import askstring
        name = askstring("Delete voice", "Type the name to delete:\n" + "\n".join(others))
        if name in others:
            engine.delete_voice(lang, name)
            self.refresh()

    def tray(self):
        img = Image.new("RGBA", (64, 64))
        ImageDraw.Draw(img).ellipse((4, 4, 60, 60), fill="#2980b9")
        def quit_app(icon):
            icon.stop()
            ui_queue.put(self.destroy)
        pystray.Icon("hebrew_reader", img, "Hebrew Reader", pystray.Menu(
            pystray.MenuItem("Open", lambda: ui_queue.put(self.deiconify), default=True),
            pystray.MenuItem("Quit", quit_app))).run_detached()

if __name__ == "__main__":
    ctypes.windll.shcore.SetProcessDpiAwareness(2)     # screen coordinates = real pixels
    if "--download" in sys.argv:
        engine.download_defaults()
    else:
        app = App()
        app.mainloop()
