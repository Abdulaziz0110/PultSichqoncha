# Pult Sichqoncha 3.0 - STATUS

Telefon kompyuter, televizor yoki panel uchun sichqoncha, klaviatura, media va taqdimot pultiga aylanadi.
applicationId `uz.pult.sichqoncha` va imzo kaliti o'zgarmadi: 2.x ustidan yangilanadi. minSdk 26.

**Muhim:** kompyuterdagi eski PultServer dasturini ham yangilang (telefondan qayta yuboring). Ekran, bufer, dastur ochish,
quvvat va dasturdan fayl yuborish faqat yangi dastur bilan ishlaydi.

## 3.0 da nima yangi
### Ulanish
- **Bitta tugma**: PultServer faylini Telegram, brauzer yoki fleshka orqali kompyuterga o'tkazish. Kod va manzil fayl nomida,
  dastur ochilgach o'zi ulanadi.
- **PIN yozish shart emas**: brauzer sahifani ochsa, telefonda "Ruxsat berasizmi?" va ikkala ekranda bir xil raqam chiqadi.
  Boshqa telefon uchun QR kod. PIN zaxira usul sifatida qoldi.
- **Avtomatik ishga tushish**: "Kompyuter yoqilganda dastur o'zi ochilsin" telefondan yoqiladi. Keyin faqat ilovani ochish kifoya.
- **Saqlangan kompyuterlar** va o'chiq kompyuterni uyg'otish signali (Wake-on-LAN).

### Funksiyalar
- **Ekran**: kompyuter ekrani telefonda ko'rinadi. Rasmga tekkan joy bosiladi, bosib tursa o'ng tugma, surish, to'liq ekran.
- **Tezkor**: dasturlar va o'z havolalari, oyna boshqaruvi, umumiy bufer (ikki tomonga).
- **Quvvat**: qulflash, ekranni o'chirish, uyqu, qayta yoqish, o'chirish (tasdiq bilan), o'chirish taymeri.
- **O'yin**: WASD yoki yo'nalishlar, bosib turiladigan tugmalar, qarash maydoni.
- **Ovoz bilan yozish** (o'zbek, rus, ingliz), raqamlar paneli.
- **Taqdimot**: nutq taymeri, lazer, qora va oq ekran. **Touchpad**: ikki barmoq bilan kattalashtirish, uch barmoq harakatlari.
- **Fayl**: kompyuter dasturidan telefonga fayl yuborish tugmasi, kelgan fayllar ro'yxati.

### Dizayn
- Yangi yorug' va qorong'i mavzu, yangi belgilar, qadamma-qadam ulanish, kompyuter dasturi endi oddiy oyna (qora konsol emas).

### Tuzatilgan xatolar
- Android 8 va 8.1 da ilova ochilishi bilan yopilib qolardi (Bluetooth HID sinfi bu versiyalarda yo'q).

## VERIFIED
GitHub Actions:
- Release APK yig'ildi va oldingi kalit bilan imzolandi, engine testlari va lint o'tdi, APK ichida PultServer.exe bor.
- Windows'da: 46 ta Python testi, exe fayl nomidagi kod bilan o'zi ulandi, kursor haqiqatan siljidi, ekran rasmi keldi, bufer ishladi,
  ikkinchi nusxa o'zi yopildi.
- Android 8.1 emulyatori: ilova ochiladi (faqat ochilishi tekshirildi).
- Android 14 emulyatori (kompyuter dasturi Linux'da, `--dry-run`: buyruqni qabul qiladi, lekin bajarmaydi):
  - 2.1 ustidan yangilanish; faylni Telegram kabi ilovaga ulashish oynasi; telefonda va brauzerda bir xil raqam, ruxsat, sahifaning PIN'siz ochilishi;
  - telefondan olingan exe yig'ilgani bilan bir xil, dasturning o'zi ulanishi, avtomatik ishga tushishni telefondan yoqish;
  - touchpad, ekran rasmida bosish, o'ng tugma va surish, to'liq ekran; dastur va sayt ochish, bufer ikki tomonga, qulflash, o'chirish
    savoli va taymer, o'yin tugmasi, slayd, pauza, jonli yozish; fayl ikki tomonga;
  - dastur qayta ochilganda ulanish, ekran 25 soniya o'chganda aloqa, keyingi safar ilovani ochishning o'zi yetishi, uyg'otish signali,
    mavzu almashishi, yopilib qolish yo'q. Jami 34 ta tekshiruv.
- `tools/verify.py`: 0 xato, 0 ogohlantirish.

## IMPLEMENTED-UNVERIFIED
- Haqiqiy telefon bilan haqiqiy kompyuter orasidagi to'liq yo'l, Wi-Fi tezligi va ekran rasmining silliqligi.
- Windows SmartScreen va antivirus xatti-harakati (exe raqamli imzosiz, ogohlantirish chiqishi mumkin).
- Windows'da qulflash, uyqu, o'chirish, qayta yoqish va dasturlarni ochishning haqiqiy bajarilishi.
- Uyg'otish signali: signal jo'natiladi, lekin kompyuter BIOS va tarmoq kartasi sozlamasiga bog'liq, Wi-Fi'da ko'pincha ishlamaydi.
- Ovoz bilan yozish: telefondagi nutq xizmatiga bog'liq, o'zbek tili har telefonda bo'lmasligi mumkin.
- Bluetooth HID va RFCOMM haqiqiy telefon, kompyuter yoki panelda; havo sichqoncha.
- Televizor yoki panel brauzerida sahifa va video.

## NOT-IMPLEMENTED
- Tarmoq trafigini shifrlash: ekran rasmi va matnlar mahalliy tarmoqda ochiq uzatiladi, begona Wi-Fi'da ishlatmang.
- Administrator oynalari (UAC) ustida bosish: dastur oddiy huquq bilan ishlaydi.
- macOS va Linux uchun kompyuter dasturi (Bluetooth usuli dasturisiz ishlashi kerak).
- Kompyuter tovushini telefonga uzatish.
- Internet orqali (boshqa tarmoqdan) ulanish.
- Faylni birinchi marta masofadan ishga tushirish: Windows bunga ruxsat bermaydi, uni bir marta odam ochadi.
