# Pult Sichqoncha 4.0 - STATUS

Telefon kompyuter, televizor yoki panel uchun pult, sichqoncha va klaviatura bo'ladi.
applicationId `uz.pult.sichqoncha` va imzo zanjiri o'zgarmadi: 3.x ustidan yangilanadi, sozlama va qurilmalar saqlanadi. minSdk 26.

## 4.0 da nima yangi
- **Ko'rinish noldan**: uzaytirgich va rezina klavishlar. Telefon vilkasi faqat ulanganda qurilma rozetkasida turadi, buyruq
  ketganda simdan uchqun o'tadi. Ilova, kompyuter oynasi, brauzer sahifasi va vidjet bir xil ko'rinishda.
- **Televizor pulti** (Wi-Fi): Android TV va Google TV, Samsung (Tizen), LG (webOS). Kanal, ovoz, ilovalar, yozish, raqamlar.
- **TV'da ochish** (DLNA): telefondagi rasm, video va musiqa televizorda, vaqt va ovoz telefondan.
- **Mening tugmalarim**: bitta bosishda bir nechta qadam (sayt, tugma, matn, kutish, ovoz, quvvat).
- **Kompyuter**: ovoz foizda, ochiq oynalar ro'yxati, YouTube'dan qidirish.
- **Xavfsizlik**: kompyuter bilan aloqa va fayllar shifrlangan (X25519, HKDF, AES-256-GCM), ikkala tomon kalitni isbotlaydi.
- **O'zi yangilanadi**: ilova GitHub Releases'dan, kompyuter dasturi telefondagi ilovadan. "Nima yangi", "Muammoni nusxalash".
- **Ilovadan tashqarida**: bosh ekran vidjeti, bildirishnomadagi tugmalar, tezkor sozlamalar tugmasi.
- Ishlatilmagan ulanish fonda 45 daqiqadan keyin o'zi uziladi (batareya), ilova ochilsa qaytadan ulanadi.

## Topilgan va tuzatilgan eski xatolar
- Bluetooth rejimi tanlangach, ilova yopilsa ham xizmat va bildirishnoma to'xtamasdi.
- Telefondagi fayl turi noma'lum bo'lsa (`octet-stream`), rasm va video oddiy fayl deb olinardi.
- Ulangan qurilma bo'lmasa, fayllar va sozlamalarga kirib bo'lmasdi.

## Tuzilishi
- `core/engine`: protokollar va hisob (Android'siz, testlari bilan). `core/engine/src/fakes`: sinov uchun yasama televizorlar.
- `app`: `link` (ulanishlar), `tv`, `net`, `hid`, `bt`, `share`, `cast`, `outside` (vidjet, bildirishnoma), `update`, `ui/look` (ko'rinish to'plami).
- `pc`: Windows dasturi (Python, qo'shimcha kutubxonasiz). `tools/art/gen.py`: ikonka, shrift, belgilar. `tools/web/build.py`: brauzer sahifalari.

## VERIFIED
- Shu yerda: 130 dan ortiq yadro testi, 65 Python testi, ilova testlari. Ilova haqiqiy `pult_server.py` va yasama televizorlar bilan: har bo'limdagi
  har tugma bosilgan, buyruq u tomonga yetgan; 3.0 sozlamalari ko'chishi; yangilanish; rang farqi 4,5:1 dan yuqori.
- Yasama televizorlar boshqa odamlarning mijozlari bilan solishtirilgan (androidtvremote2, samsungtvws, aiowebostv).
- Har ekran rasmi: yorug', qorong'i, 320 dp, katta yozuv, yonbosh, klaviatura ochiq.
- GitHub Actions: Windows'da exe o'zi ulanadi, kursor siljiydi, ekran rasmi keladi, o'zini yangilab qaytadi; emulyatorda (Android 14 va 8.1)
  3.0 ustiga yangilanish va asosiy yo'llar (`.github/ci/emu.py`).

## IMPLEMENTED-UNVERIFIED
- Haqiqiy televizorlar, haqiqiy Wi-Fi, Bluetooth HID va ovoz bilan yozish: qurilma kerak.
- DLNA'ni qaysi televizorlar qaysi video turlarini ochishi.
- Windows SmartScreen va antivirus xatti-harakati (exe raqamli imzosiz).
- O'zi yangilanish: birinchi ochiq Release chiqqandan keyin ishlaydi.

## NOT-IMPLEMENTED
- Chromecast va AirPlay protokollari; Linux va macOS uchun kompyuter dasturi.
