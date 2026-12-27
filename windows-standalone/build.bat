@echo off
cd /d "%~dp0"
py -3.12 -m venv .venv || goto :fail
if not exist "%ProgramFiles%\Tesseract-OCR\tesseract.exe" winget install -e --id UB-Mannheim.TesseractOCR || goto :fail
call .venv\Scripts\activate.bat
pip install -r requirements.txt || goto :fail
rem kokoro-onnx installs "phonemizer" over piper-onnx's "phonemizer-fork" (same folder): put the fork back last
pip install --force-reinstall --no-deps phonemizer-fork || goto :fail
pyinstaller --noconfirm --noconsole --name HebrewReader --collect-all phonikud --collect-all phonikud_onnx --collect-all piper_onnx --collect-all kokoro_onnx --copy-metadata kokoro-onnx --collect-all espeakng_loader --collect-all phonemizer --collect-all language_tags --collect-all huggingface_hub --collect-all winrt app.py || goto :fail
xcopy /e /i /y "%ProgramFiles%\Tesseract-OCR" dist\HebrewReader\tesseract >nul || goto :fail
echo Downloading models...
start /wait "" dist\HebrewReader\HebrewReader.exe --download || goto :fail
echo Done: dist\HebrewReader
pause
exit /b 0
:fail
echo BUILD FAILED - see messages above or dist\HebrewReader\reader.log
pause
exit /b 1
