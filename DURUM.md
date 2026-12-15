# DURUM — AccessGrab

Son güncelleme: 15.12.2026

## Ne bu?
Android için %100 ekran okuyucu ve erişilebilirlik odaklı medya yöneticisi.
Ses/video indirme, radyo, ekolayzer, şarkı tanıma, video özeti gibi özellikler.
Hedef kitle: görme engelli ve az gören kullanıcılar (TalkBack tam uyumlu).

## Teknoloji
- Kotlin 2.0, Jetpack Compose, Gradle KTS
- `applicationId`: `com.baverelci.accessgrab`
- `versionName` 3.1.0 / `versionCode` 27
- minSdk 24, targetSdk 35, compileSdk 35
- F-Droid uyumlu (fastlane metadata: tr-TR + en-US)

## Derleme
```bat
gradlew.bat assembleRelease
```
APK çıktısı: `app\build\outputs\apk\release\`
Debug: `gradlew.bat assembleDebug`

## Klasör haritası
- `app/src/main/java/` — Kotlin kaynakları (42 .kt dosyası)
- `app/src/main/res/` — kaynaklar, ses efektleri (`raw/accessgrab_chime.wav`)
- `assets/logo.png` — marka görseli
- `fastlane/metadata/` — mağaza açıklamaları, ekran görüntüleri
- `README.md` — tanıtım + mimari dokümantasyonu

## Şu anki durum
- Son sürüm: **v3.1.0** (commit `742baa7` — v3.0.1 üzerine)
- GitHub: `https://github.com/bawer-elci/AccessGrab` (dal: `main`)
- ⚠️ **18 dosyada commit edilmemiş değişiklik var** — önce gözden geçir, commit + push et.

## Sıradaki işler
- [ ] 18 değişikliği incele, commit + push
- [ ] (buraya eklenecek)

## Agent'a notlar
- **Erişilebilirlik pazarlık konusu değil:** her dokunma hedefi ≥48dp, `contentDescription` zorunlu.
- TalkBack ile test edilmeden "bitti" denmez.
- Türkçe metinler `strings.xml` üzerinden; kod içine gömme.
- Büyük dosyaları baştan okuma; `grep`/`Select-String` ile hedefe git (token tasarrufu).
