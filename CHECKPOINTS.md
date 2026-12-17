# Checkpoint log

Пълна история на разговора: [История на задачите.txt](История%20на%20задачите.txt)  
Office 2003 копия: папка [docs/](docs/)  
Тест на телефон: [ТЕСТ-НА-ТЕЛЕФОН.txt](ТЕСТ-НА-ТЕЛЕФОН.txt)

## Checkpoint 10 — 2026-12-17 ~03:17 (Europe/Sofia, UTC+2) — сейф преди почивка

**Статус:** APK **0.1.7** е на сайта и инсталирана на телефона; GitHub Actions Build APK е **зелен**.  
Реален запис на обаждане **още НЕ е потвърден** — тестът е отложен от потребителя.

**Сайт:** https://call-recorder.evtinko-bg.com → `count.php` = version **0.1.7** (изтеглено 38 пъти към сейфа).  
**GitHub:** https://github.com/filipovrz/call_recorder · `master` @ `435ff31` (CI fix) + merge на 0.1.7.  
**Локален APK:** `deploy/public_html/downloads/evtinko-call-recorder.apk`  
**Тест:** [ТЕСТ-НА-ТЕЛЕФОН.txt](ТЕСТ-НА-ТЕЛЕФОН.txt)

**Готово до тук:**
- [x] Код Xiaomi/HyperOS (v0.1.7)
- [x] Локален билд + качване на хоста (версията на сайта = 0.1.7)
- [x] Инсталация на телефона (след Play Protect)
- [x] CI оправен (setup-android@v4)
- [ ] Реален тест с обаждане + чуваем аудио файл

**След почивка:** тестов разговор на високоговорител → кажи дали файлът се чува.

## Checkpoint 9 — 2026-12-16 ~03:57 (Europe/Sofia, UTC+2)

**Статус:** кодът за реален запис е оправен (Xiaomi/HyperOS фокус); **APK v0.1.7 е билдната**.  
Реален аудио тест на физически Xiaomi **чака потребителя** (няма телефон на тази машина).

**Версия:** 0.1.7 (versionCode 8)  
**APK:**
- `deploy/public_html/downloads/evtinko-call-recorder.apk`
- `evtinko-call-recorder-0.1.7-debug.apk` (копие в корена на проекта)

**Какво е оправено:**
- Синхронизирано включване на високоговорител (предишна race → speaker OFF)
- Множество sample rates / audio sources + тишина-рестарт
- Wake lock + battery unrestricted + Xiaomi Автостарт бутони в UI
- Забавяне след OFFHOOK за HyperOS; настройките за аудио източник вече се ползват
- Ясни съобщения при почти празен файл

**Валидация без телефон:** Gradle assembleDebug OK; aapt badging v0.1.7; `assets/app_version.txt` = 0.1.7; RECORD_AUDIO + REQUEST_IGNORE_BATTERY_OPTIMIZATIONS в APK.

**Следва:** инсталирай APK → тест по `ТЕСТ-НА-ТЕЛЕФОН.txt` → качи APK на хоста ако тестът е OK.

## Checkpoint 8 — 2026-07-21 ~05:18 (сейф преди сън)

**Статус:** записът на реално устройство още НЕ работи надеждно (потребителят потвърди).  
**Последна версия в код/APK:** 0.1.6 (PCM/WAV + защита от фалшив IDLE).  
**GitHub:** https://github.com/filipovrz/call_recorder  
**Сайт:** https://call-recorder.evtinko-bg.com  
**Локален APK:** `deploy/public_html/downloads/evtinko-call-recorder.apk`

**Утре (приоритет №1):** да се накара записът реално да пише файл на Xiaomi/HyperOS — микрофон по време на обаждане, права, battery, AudioRecord.

**Готово покрай това:**
- Лендинг + PHP брояч; версия от APK (`assets/app_version.txt`)
- Sideload без overlay (известия / автозапис)
- docs/*.doc за Office 2003

## Checkpoint 7 — 2026-07-21 (сейф преди тест)

v0.1.1 both-sides + export; лендинг + брояч.

## Checkpoint 6 — 2026-07-21

Compose import fix; overlay polish; Actions APK.

## Checkpoint 5 — 2026-07-20

Rename → `andro_call_recorder`.

## Checkpoint 4 — 2026-07-20

Пълен сейф; лендинг; Actions; GitHub.

## Checkpoint 3–1 — 2026-07-20

Лендинг, бранд, scaffold.
