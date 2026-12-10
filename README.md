# Ascend app (online, with coach)

The app is a thin Android shell that opens your live Ascend page.
Change www/index.html, push to GitHub, and the app updates itself. No new APK.

## One-time setup
1. Create a GitHub repo, upload this whole folder (branch: main).
2. Repo Settings > Pages > Source: choose "GitHub Actions".
3. Actions tab > run "Ascend - deploy page and build APK" (or just push).
4. When green, open the run and download "Ascend-APK". Unzip it.
5. Send app-debug.apk to your phone and install it (allow "install unknown apps").
6. Open Ascend, tap Allow on the notification question.

## What the coach does
- Reads what you logged (sleep, training, screen time, goals) and tells you straight.
- Speaks out loud when you open the app (Status > Coach > Speak, or Voice ON/OFF).
- Sends reminders at 07:00, 12:30, 17:00, 20:00 and 21:30. Messages refresh every time you open the app.
