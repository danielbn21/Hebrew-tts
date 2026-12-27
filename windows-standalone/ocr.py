"""Stage 2: drag a box on screen, OCR it offline with Tesseract (Hebrew + English)."""
import ctypes, os, re, shutil
from pathlib import Path
import tkinter as tk
import pytesseract
from PIL import Image, ImageGrab, ImageOps, ImageStat, ImageTk
import engine

os.environ["TESSDATA_PREFIX"] = str(engine.MODELS / "tessdata")
_overlay, _close = None, None

def cancel_region():
    if _overlay and _overlay.winfo_exists():
        _close()

def select_region(root, done):
    """Freeze the screen, let the user drag a box, then call done(image), or done(None) if cancelled."""
    global _overlay, _close
    if _overlay and _overlay.winfo_exists():
        return
    x, y, w, h = (ctypes.windll.user32.GetSystemMetrics(i) for i in (76, 77, 78, 79))  # all monitors
    previous = ctypes.windll.user32.GetForegroundWindow()     # the overlay takes the focus
    shot = ImageGrab.grab(all_screens=True)
    win = _overlay = tk.Toplevel(root)
    win.overrideredirect(True)
    win.geometry(f"{w}x{h}+{x}+{y}")
    win.attributes("-topmost", True)
    canvas = tk.Canvas(win, highlightthickness=0, cursor="crosshair")
    canvas.pack(fill="both", expand=True)
    canvas.photo = ImageTk.PhotoImage(shot.point(lambda v: v * 7 // 10))     # dimmed
    canvas.create_image(0, 0, image=canvas.photo, anchor="nw")
    start, box = [0, 0], canvas.create_rectangle(0, 0, 0, 0, outline="#00aaff", width=2)

    def close(image=None):
        win.destroy()
        ctypes.windll.user32.SetForegroundWindow(previous)
        done(image)

    _close = close

    def press(e):
        start[:] = e.x, e.y

    def drag(e):
        canvas.coords(box, *start, e.x, e.y)

    def release(e):
        left, right = sorted((start[0], e.x))
        top, bottom = sorted((start[1], e.y))
        big_enough = right - left > 8 and bottom - top > 8
        close(shot.crop((left, top, right, bottom)) if big_enough else None)

    canvas.bind("<ButtonPress-1>", press)
    canvas.bind("<B1-Motion>", drag)
    canvas.bind("<ButtonRelease-1>", release)
    canvas.bind("<Button-3>", lambda e: close())
    win.bind("<Escape>", lambda e: close())
    win.focus_force()

def read_image(image):
    exe = engine.BASE / "tesseract" / "tesseract.exe"
    if not exe.exists():        # running from source
        exe = Path(shutil.which("tesseract") or r"C:\Program Files\Tesseract-OCR\tesseract.exe")
    pytesseract.pytesseract.tesseract_cmd = str(exe)
    # Screen text is small: enlarge it, make it dark-on-light, and add a margin.
    img = ImageOps.grayscale(image)
    if ImageStat.Stat(img).median[0] < 128:
        img = ImageOps.invert(img)
    img = img.resize((img.width * 3, img.height * 3), Image.LANCZOS)
    img = ImageOps.expand(img, border=30, fill=img.getpixel((0, 0)))
    for mode in (3, 6):         # automatic layout, then "one block of text"
        text = pytesseract.image_to_string(img, lang="heb+eng", config=f"--psm {mode}")
        text = re.sub(r"[\u200e\u200f\u202a-\u202e\u2066-\u2069]", "", text).strip()
        if text:
            return text
    return ""
