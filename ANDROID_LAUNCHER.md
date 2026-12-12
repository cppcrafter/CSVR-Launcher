# CSVR: лаунчер и новый Android

При открытии приложения теперь запускается **лаунчер**
(`LauncherActivity`), а не сам движок. Игру можно запустить как на шлеме
Quest, так и на обычном телефоне с современным Android (цель — API 35,
Android 15; минимум — Android 8 / API 26).

## Как пользоваться лаунчером

1. Нажмите «Выбрать папку…» и укажите папку, в которой лежат **`cstrike`**
   и **`valve`** (такую раскладку даёт установленный Counter-Strike 1.6 /
   сборка со Steam). Путь можно также вписать вручную, например
   `/storage/emulated/0/xash` или `/storage/emulated/0/CS`. Если указать
   саму папку `cstrike`, лаунчер сам возьмёт её родителя.
2. На Android 11+ нативный движок не ходит по папкам без специального
   разрешения: нажмите «Разрешить доступ к файлам игры» и включите
   доступ «Все файлы» для приложения (это `MANAGE_EXTERNAL_STORAGE`).
   Без этого папки, выбранные через проводник, движку не видны.
3. Выберите игру (`cstrike` или `valve`), **DPI** ползунком
   (120–640; DPI пересчитывается в чувствительность движка:
   `sensitivity = DPI / 160`, т.е. 480 DPI = дефолтные 3.0), карту
   (список строится из `<игра>/maps/*.bsp`, если папка недоступна —
   из официального списка CS 1.6) и лимит FPS.
4. Нажмите **ЗАПУСК**. Лаунчер передаёт в движок папку
   (`XASH3D_BASEDIR`), игру (`XASH3D_GAME`) и аргументы
   `-console -log +sensitivity … +fps_max … +map …`.
   Настройки запоминаются и подставляются при следующем запуске.

Проверка папок (`cstrike: OK`, `valve: OK`) показывается прямо в лаунчере
при вводе пути.

## Что изменено для нового Android

* `targetSdk`/`compileSdk` 26/34 → **35**, AGP 8.7.3, Kotlin 2.0.21,
  Gradle 8.9 (нужен JDK 17).
* Запрос `READ/WRITE_EXTERNAL_STORAGE` при старте убран: на Android 13+
  он всегда возвращался как «отклонено» и завершал приложение
  (`System.exit(0)` в `onRequestPermissionsResult`). Остался только
  необязательный `RECORD_AUDIO` (голосовой чат) — его отказ игру не валит.
  Разрешения на хранилище ограничены `maxSdkVersion=32`, вместо них —
  доступ ко всем файлам через лаунчер.
* `uses-feature vr.headtracking` и `glEsVersion` больше не `required=true`,
  иначе APK не устанавливался на обычные телефоны без VR.
* Нативные библиотеки собираются NDK 27, который по умолчанию выравнивает
  `.so` под страницы 16 КБ (требование Android 15 для targetSdk 35).
* В CMake Python 2.7 заменён на Python 3 (Python 2 нет в свежих CI).

## Сборка APK

```bash
git clone --recursive https://github.com/Team-Beef-Studios/CSVR.git
cd CSVR/android
./gradlew assembleRelease   # или assembleCi, как в GitHub Actions
```

Нужны JDK 17, Android SDK platform 35 и NDK 27.2.12479018
(указаны в `android/app/build.gradle.kts`). Готовый APK собирается на
push в GitHub Actions (джоб `android`, артефакт Android).
