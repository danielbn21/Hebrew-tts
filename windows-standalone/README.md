# Hebrew Reader (Windows standalone)

Needs Python 3.12 and internet **for the build only**. Run `build.bat`, then copy `dist\HebrewReader`
anywhere writable (not Program Files) and start `HebrewReader.exe`.

Hotkey (default Ctrl+Alt+H): reads the selection; press again to stop; again to resume.
A different selection starts over with the new text.

Screen text (default Ctrl+Alt+O): drag a box around text in an image; Esc cancels. The read hotkey
then stops and resumes it. The recognised text also appears on the Speak tab so you can check it.

- The build installs Tesseract (Apache-2.0) with winget if it is missing, and copies it into the app.
- To read from apps running as administrator, run the reader as administrator too.
- Only text on the clipboard is restored after copying a selection.
- eSpeak NG is GPL-3.0 and the Phonikud voices are non-commercial: check before sharing.

## English engine
Setup tab, **English voice**: choose **Piper** (default), **Kokoro** or **Windows**.
Windows uses the English voices installed in Windows and needs no download. Kokoro downloads about 355 MB the
first time you select it, then offers American and British voices. Hebrew is unaffected.
The Kokoro model and voices are Apache-2.0; `kokoro-onnx` is MIT.

## Screen capture controls
Press the capture hotkey again to cancel (also Esc or right-click). While the spinner turns, either hotkey cancels.
Afterwards the read hotkey pauses and resumes the captured text, until you capture again or select different text.
