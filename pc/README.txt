Pult Sichqoncha: kompyuter dasturi (Windows 10 va 11)
=====================================================

ULASH
Telefondagi ilovada "Kompyuter" ni tanlang va dasturni kompyuterga o'tkazing: Telegram, brauzer yoki fleshka bilan.
Faylni ikki marta bosing, telefonga o'zi ulanadi.
Fayl nomini o'zgartirmang: unda telefonning kaliti va manzili yozilgan. Faylni boshqalarga bermang.

OYNA
- Telefonga fayl yuborish: fayllar telefonning Download/Pult papkasiga tushadi.
- Kelgan fayllar: kompyuterda Загрузки\Pult papkasi.
- Windows bilan birga ochilsin: yoqsangiz, faylni ko'chirmang va o'chirmang.

O'ZI ULANMASA
Telefonda "Kod bilan ulash" ni oching, kompyuterni tanlang va oynadagi 6 xonali kodni yozing.
Windows tarmoq haqida so'rasa, "Разрешить доступ" ni bosing.

XAVFSIZLIK
Telefon bilan aloqa va fayllar shifrlangan (X25519, AES-256-GCM). Dastur faqat o'z telefoningizga ulanadi.
Yangi versiyani telefondagi ilova yuboradi, dastur o'zini almashtirib, qayta ochiladi.

DASTURCHI UCHUN
python pult_server.py                                 oddiy ishga tushirish (faqat Windows)
python pult_server.py --dry-run --no-window           tugmalarni bosmasdan, istalgan tizimda sinash
python -m unittest test_pult_safe test_pult_server    testlar
