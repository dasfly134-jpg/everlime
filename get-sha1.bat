@echo off
chcp 65001 >nul
echo Получение SHA-1 для Firebase...
echo.

set "KEYTOOL="
if exist "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" (
    set "KEYTOOL=C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
)
if exist "C:\Program Files\Android\Android Studio\jre\bin\keytool.exe" (
    set "KEYTOOL=C:\Program Files\Android\Android Studio\jre\bin\keytool.exe"
)
if exist "%LOCALAPPDATA%\Programs\Android Studio\jbr\bin\keytool.exe" (
    set "KEYTOOL=%LOCALAPPDATA%\Programs\Android Studio\jbr\bin\keytool.exe"
)

if "%KEYTOOL%"=="" (
    echo Java/Keytool не найден. Укажите путь к keytool вручную или используйте Android Studio:
    echo Gradle -^> app -^> Tasks -^> android -^> signingReport
    pause
    exit /b 1
)

"%KEYTOOL%" -list -v -keystore "%USERPROFILE%\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android 2>nul

if errorlevel 1 (
    echo.
    echo Ошибка. Убедитесь, что debug.keystore существует:
    echo %USERPROFILE%\.android\debug.keystore
    echo.
    echo Создайте проект в Android Studio и выполните Build -^> Build Bundle(s) / APK(s)
    echo чтобы сгенерировать keystore.
)

echo.
pause
