@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo Push to https://github.com/dasfly134-jpg/everlime
echo.
where gh >nul 2>&1 || (
  echo Install: winget install GitHub.cli
  pause
  exit /b 1
)
gh auth status >nul 2>&1 || gh auth login
git remote remove origin 2>nul
git remote add origin https://github.com/dasfly134-jpg/everlime.git
git push -u origin main
if errorlevel 1 (
  gh repo create dasfly134-jpg/everlime --public --source=. --remote=origin --push
)
echo Done: https://github.com/dasfly134-jpg/everlime
pause
