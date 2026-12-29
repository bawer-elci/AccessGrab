# AccessGrab

<p align="center">
  <img src="assets/logo.png" alt="AccessGrab Logo" width="140" />
</p>

<p align="center">
  <strong>Android için %100 Ekran Okuyucu ve Erişilebilirlik Odaklı Medya Yöneticisi</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=android&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Mimari-MVVM-success?style=for-the-badge" alt="MVVM" />
  <img src="https://img.shields.io/badge/TalkBack-%25100%20Eri%C5%9Fibillik-00C853?style=for-the-badge" alt="TalkBack" />
  <img src="https://img.shields.io/badge/Lisans-GPLv3-blue?style=for-the-badge" alt="Lisans GPLv3" />
  <img src="https://img.shields.io/badge/S%C3%BCr%C3%BCm-v3.2.0-orange?style=for-the-badge" alt="Version" />
</p>

---

## 🌟 Proje Hakkında

**AccessGrab**, dijital içeriklere erişimde karşılaşılan engelleri ortadan kaldırmak amacıyla geliştirilmiş, **açık kaynak kodlu ve özgür** bir Android uygulamasıdır. Günümüzdeki birçok indirme aracının karmaşık, reklam dolu ve ekran okuyucular tarafından okunamaz arayüzlerine karşın; **AccessGrab** tamamen görme engelli bireyler, ekran okuyucu (**TalkBack**) kullanıcıları ve sade bir deneyim arayanlar için tasarlanmıştır.

Uygulama; medya indirme süreçlerini, canlı ilerleme durumlarını ve dosya yönetimini sesli ve anlaşılır geri bildirimlerle kullanıcıya aktarır.

---

## 🚀 Öne Çıkan Özellikler (v3.2.0)

- **Erişilebilir Özel Ses Efektleri (İndirme, Arama, Uyarı ve Bildirim):** Ekran okuyucu kullanıcıları için indirme tamamlandığında, arama sonuçları listelendiğinde, hata/uyarı oluştuğunda ve yeni güncelleme/duyuru geldiğinde birbirinden ayırt edilebilir özel nostaljik sesli ipuçları.
- **Simultane Türkçe Sesli Dublaj Modu:** Yabancı dildeki YouTube videolarını izlerken orijinal sesi belgesel gibi %20 seviyesine kısıp videodaki konuşmaları zamanlamalı olarak Türkçe seslendirme.
- **Bilgisayar (NVDA / JAWS) Kablosuz Köprüsü:** Kütüphane sekmesinden tek dokunuşla yerel Wi-Fi sunucusu başlatarak telefon kütüphanesini bilgisayardan %100 ekran okuyucu uyumlu web arayüzüyle kablosuz dinleme, bilgisayara indirme ve bilgisayardan telefona MP3/MP4 aktarma.
- **Media3 ExoPlayer & Cihaz İçi Hızlı YouTube Video/Ses Motoru:** YouTube video ve seslerini telefonun kendi bağlantısıyla 1 saniyede açma, donanımsal `MediaMuxer` ile sıfır bot engeliyle hızlı MP4 ve yüksek kaliteli ses indirme, HLS destekli 0.5 saniyede açılan canlı radyolar.
- **AccessGrab Canlı Radyo & Radyodaki Şarkıyı Bulma:** Ana ekrandaki **AccessGrab Radyo** butonuyla Türkü, Arabesk, Türkçe Pop, Haber, Kur'an & Tasavvuf, Nostalji kategorilerini, yerel il ve dünya radyolarını ekran kapalıyken bile kesintisiz dinleme, favorilere ekleme ve **"Radyoda Çalan Bu Şarkıyı Bul & İndir"** ile yayını kesmeden şarkıyı tanıyıp indirme.
- **13 Platform Sosyal Medya Desteği:** YouTube (Video, Shorts, Müzik, Oynatma Listesi), Instagram (Hikayeler / Stories, Öne Çıkanlar / Highlights, Reels, Gönderiler), TikTok (Filigransız HD), X / Twitter (Video, GIF, `t.co`), Facebook, SoundCloud, Pinterest (`pin.it`), Reddit (`v.redd.it`), Threads, Dailymotion, Vimeo, Twitch ve Kick (`kick.com`) kliplerini tek dokunuşla yüksek hızda MP4 veya MP3 olarak indirme.
- **Donanımsal Bas Güçlendirici, Ekolayzır, Tekrarla, Karışık Çal & Saniye İşaretleme:** Oynatıcıda `Normal / Güçlü Bas / Net Konuşma / Akustik & Konser` ses profilleri (`BassBoost` & `Equalizer`), Tek Parça Tekrarı (`Loop`), Karışık Çalma (`Shuffle`) ve uzun kayıtlarda sesli yer imi (`Saniyeyi İşaretle`).
- **Şarkı Sözleri (`Lyrics`) & Akıllı Kısa Video Özeti Bilgi Kartı:** Çalan veya aranan şarkının sözlerini tek dokunuşla okuma/kopyalama ve uzun videoları maddeler halinde Türkçe özetleme.
- **İnternetsiz Çevrimdışı Videoyu Sese Dönüştürücü & Çoklu Seçim:** Kütüphane'de indirilen MP4 videoları hiç internet harcamadan 1 saniyede saf sese (`M4A`) dönüştürme ve **Çoklu Seç** moduyla toplu paylaşma/silme.
- **Sıfır Tıklamayla Paylaş-İndir & Uygulama Simgesi Kısayolları:** Diğer uygulamalardan `Paylaş -> AccessGrab` seçildiğinde beklemeden otomatik MP3/MP4 indirme ve ana ekran simgesine uzun basma kısayolları.
- **Uygulama İçi Müzik Tanıma Asistanı ("Çalan Şarkıyı Bul"):** Ortamda duyduğunuz bir müziği tek dokunuşla 6 saniye dinleyerek şarkıyı ve sanatçıyı tanıyan, doğrudan HD oynatıcıda açan ve indirme listesini hazırlayan akıllı müzik asistanı.
- **Kalıcı Arama Sonuç Listesi & Geri Tuşu Koruması:** Kelimeyle veya sesle arattığınız şarkılardan birini MP3 veya video olarak indirdiğinizde arama listeniz kaybolmaz; detay ekranından Geri tuşuyla tekrar yazmadan aynı listeye dönebilirsiniz.
- **720p HD Tam Ekran Video Oynatıcı & 5 Sn Otomatik Geçiş:** YouTube tarzı **Tam Ekrana Geç** modu, **Önceki / Sonraki Video** geçişi, video bittiğinde **5 saniyede sıradaki videoya otomatik geçiş**, `10 sn` ileri/geri sarma, oynatma hızı (`1x` – `2x`) ve **`%200` Ses Güçlendirici (`LoudnessEnhancer`)**.
- **Samsung / Xiaomi Çift SIM Garantili 30 Saniye Zil Sesi Kesici & Ses Atama:** İzin ekranından dönüldüğünde otomatik tamamlanan, videolardan saf ses ayıklayarak sessiz zil sesi sorununu çözen **Zil Sesi**, **Alarm Sesi** ve **Bildirim Sesi** atama sistemi.
- **YouTube Oynatma Listesi (Playlist) Toplu İndirme & Çoklu Kuyruk:** Tüm oynatma listesini veya arama sonuçlarını tek dokunuşla sırayla toplu MP3/MP4 indirme.
- **Videonun Konuşma Metnini / Altyazısını Okuma:** Videodaki konuşma metnini ve altyazıları erişilebilir bilgi kartında okuma ve panoya kopyalama.
- **WhatsApp Durumu İçin 30 Saniyelik Video Bölücü:** Uzun videoları kayıpsız olarak 30 saniyelik parçalara bölüp doğrudan WhatsApp Durumu'nda paylaşma.
- **Az Görenler İçin Ultra Yüksek Kontrast (Siyah/Sarı) & Dev Yazı Modu:** Tek anahtarla tüm arayüzü yüksek kontrastlı sarı-siyah temaya ve büyük puntolu yazılara dönüştürme.
- **Akıllı Pil Tasarruflu Arka Plan Bildirim ve Güncelleme Sistemi:** Uygulama kapalıyken bile şarj tüketmeden yeni sürüm ve duyuruları özel kristal melodiyle bildirme ve uygulama içinden tek dokunuşla güncelleme kurulumu.

---

## 🛠️ Teknik Mimari ve Mühendislik Detayları

AccessGrab, Google'ın modern Android geliştirme standartlarına (Modern Android Development - MAD) tam uyumlu olarak inşa edilmiştir:

### 1. Mimari Tasarım Deseni (MVVM & UDF)
- **Model-View-ViewModel (MVVM):** İş mantığı ile UI katmanı kesin çizgilerle birbirinden ayrılmıştır.
- **Unidirectional Data Flow (UDF):** Kullanıcı etkileşimleri ViewModel'e olay (Event) olarak iletilir; UI durumu ise reaktif bir akışla (`StateFlow`) tek yönde ekrana beslenir. Bu sayede ekran döndürme ve arka plan geçişlerinde durum kaybı yaşanmaz.

### 2. Modern UI & Tasarım Sistemi
- **Jetpack Compose:** Tamamen bildirimsel (declarative) Compose bileşenleri ile yazılmıştır; klasik XML görünüm hiyerarşisi kullanılmamıştır.
- **Material Design 3 (Material You):** Yüksek kontrastlı tema desteği, dinamik tipografi ve dokunma hedefleri ile hem estetik hem de ergonomik bir görsel deneyim sunar.
- **Canlı Durum Göstergeleri:** İndirme esnasında hem lineer ilerleme çubuğu hem de dinamik yüzdelik (`%45`) ve megabayt (`12.4 MB / 28.5 MB`) göstergeleri UI üzerinde eşzamanlı güncellenir.

### 3. Asenkron Akış ve İş Parçacığı Yönetimi
- **Kotlin Coroutines:** Uzun süren I/O ve ağ işlemleri UI (Main) iş parçacığını bloke etmeden `Dispatchers.IO` üzerinde optimize şekilde yürütülür.
- **StateFlow & SharedFlow:** Reaktif veri akışları kullanılarak indirme yüzdeleri ve durum mesajları anlık olarak arayüze taşınır.

### 4. İndirme Motoru ve Sistem Entegrasyonu
- **Android `DownloadManager` API:** Cihazın yerel indirme motoru ile tam entegredir. Uygulama arka plana atılsa veya ekran kilitlense bile indirmeler sistem seviyesinde kesintisiz devam eder.
- **Sistem İlerleme Takibi (Querying):** Arka planda çalışan periyodik sorgulayıcı, indirilen baytları ve toplam dosya boyutunu milisaniyelik hassasiyetle hesaplar.
- **`BroadcastReceiver` Desteği:** İndirme tamamlandığında sistem yayını yakalanır, dosya cihazın yerel `İndirilenler` dizinine kaydedilir ve kullanıcıya anında geri bildirim sağlanır.

### 5. Derinlemesine Erişilebilirlik Mühendisliği (A11y)
- **Gelişmiş Semantik (Semantics API):** Tüm butonlar, simgeler ve metin alanları TalkBack için özel olarak etiketlenmiştir.
- **Canlı İlerleme Seslendirmesi (`liveRegion`):** İndirme esnasında değişen yüzdeler ve durum bildirimleri ekran okuyucu tarafından periyodik ve akıcı şekilde seslendirilir.
- **Ergonomik Dokunma Hedefleri:** Tüm etkileşimli alanlar en az `48x48 dp` dokunma alanına sahiptir; böylece motor beceri kısıtı bulunan kullanıcılar da kolayca erişebilir.
- **Focus Yönetimi:** Ekranlar arası geçişte veya hata durumlarında ekran okuyucu odağı otomatik olarak ilgili durum mesajına taşınır.

### 6. Güvenlik, Dosya Sağlayıcı ve Paketleme
- **Android `FileProvider`:** Android 7.0+ ve Android 14+ sürümlerinde güvenli dosya paylaşımı ve uygulama güncellemesi için `content://` URI standartları uygulanmıştır.
- **Çift Katmanlı APK İmzalama (v1 + v2 Scheme):** Uygulama hem eski hem yeni nesil Android cihazlarda kurcalanmaya karşı tam koruma sağlayan `APK Signature Scheme v1 ve v2` ile imzalanmıştır.
- **Dahili Güncelleme Mekanizması:** Uygulama içinden sürüm kontrolü yapılarak doğrudan `PackageInstaller` aracılığıyla güvenli kurulum tetiklenir.

---

## 🔨 Kaynak Koddan Derleme (Build from Source)

Projeyi kendi bilgisayarınızda derlemek için:

1. Bu depoyu klonlayın:
   ```bash
   git clone https://github.com/bawer-elci/AccessGrab.git
   cd AccessGrab
   ```
2. Android Studio (Ladybug / Iguana veya üstü) ile projeyi açın veya komut satırından derleyin:
   ```bash
   # Debug APK derleme:
   ./gradlew assembleDebug

   # Release APK derleme:
   ./gradlew assembleRelease
   ```
3. Derlenen `.apk` dosyası `app/build/outputs/apk/` klasöründe oluşacaktır.

---

## 📥 Hazır APK İndirme (Her Zaman En Güncel Sürüm)

Uygulamayı doğrudan cihazınıza kurup denemek için kalıcı indirme bağlantıları:

- 👉 **[AccessGrab v3.2.0 Doğrudan APK İndir (Ana Sunucu)](https://baverelci.com.tr/AccessGrab.apk)**
- 🌐 **[AccessGrab İndirme Sayfası](https://baverelci.com.tr/accessgrab/indir)**
- 📦 **[GitHub Releases En Son Sürüm APK](https://github.com/bawer-elci/AccessGrab/releases/latest/download/AccessGrab.apk)**

---

## 📜 Lisans (License)

Bu proje **GNU General Public License v3.0 (GPLv3)** lisansı altında lisanslanmıştır. 

* Projeyi özgürce inceleyebilir, değiştirebilir ve geliştirebilirsiniz.
* Bu projeyi temel alan veya kullanan tüm türev çalışmalar da **GPLv3 lisansı ile açık kaynak kalmak zorundadır**.
* Detaylar için [LICENSE](LICENSE) dosyasına göz atabilirsiniz.

---

## ⭐ Projeye Destek Olun

Eğer bu proje işinize yaradıysa ve erişilebilir açık kaynak yazılım hareketine destek olmak isterseniz, sayfanın sağ üst köşesindeki **⭐ Star (Yıldız)** butonuna basarak projeyi öne çıkarabilirsiniz!

---

## 👨‍💻 Geliştirici

- **Geliştirici:** [Baver Elçi](https://github.com/bawer-elci)
- **GitHub:** [@bawer-elci](https://github.com/bawer-elci)
- **Web Sitesi:** [baverelci.com.tr](https://baverelci.com.tr)
- **E-Posta:** bawerelci7221@gmail.com
