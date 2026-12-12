# PostgreSQL incelemesi ve test sonuçları

**21 Kasım 2026 · PostgreSQL 18.6.** İnceleme, SQL for Project tesliminde kullanılacak şema üzerinde yapıldı. Boş veritabanına kurulum ve ikinci kurulum başarılı oldu. Son şemada 79 tablo, 79 birincil anahtar ve 117 yabancı anahtar sayıldı. Hocanın istediği tablo ve ilişki kurulumu tamamlandı. Aşağıdaki iş akışı sonuçları, doğrudan PostgreSQL’e kayıt yazıldığında gözlenen davranışı anlatır. [SQL dosyası](../marketlab_postgres.sql) · [SQL kodunun anlatımı](POSTGRESQL_ANLATIM.md)

## İlk incelemede ne bozuluyordu?

| İlk sürümde doğrulanan durum | Yapılan değişiklik | Sonuç |
| --- | --- | --- |
| A satıcısından alınan X varyantı için B satıcısının Y varyantı rezerve edilebiliyordu. Aynı kalem yanlış satıcının sevkiyatına da eklenebiliyordu. | İlan kimliği sipariş kalemi, rezervasyon ve ilan arasında birleşik yabancı anahtarlarla bağlandı. Sevkiyat, o satıcı ve depodaki rezervasyonla karşılaştırıldı. | Yanlış satıcı veya varyant reddedildi. Doğru satıcının iki farklı deposundan rezervasyon kabul edildi. |
| 1 adet sipariş edilmiş kalem için 9 adet rezervasyon, sevkiyat ve iade kaydedilebiliyordu. | İşlem sonunda tam rezervasyon, satıcı/depo başına birikimli sevkiyat tavanı ve kalem başına birikimli aktif iade tavanı kontrol edildi. | Eksik ve fazla rezervasyon, fazla sevkiyat ve fazla aktif iade reddedildi. |
| Bir bağlantı müşteri alt türünü eklerken diğeri hesabı personel rolüne geçirebiliyordu. Ardından aynı kimlik iki alt türde bulunabiliyordu. | Alt türün sabit rolü ile hesap kimliği tek yabancı anahtar olarak doğrulandı. | Her iki işlem sırası da denendi. Çakışan işlem yabancı anahtar hatası verdi. |

## Hangi durumlar denendi?

- Beş adetlik bir kalem iki depoya 3 + 2 bölündü. Bir depoda birden fazla kısmi sevkiyat yapılabildi. Aynı deponun payını aşan sevkiyat reddedildi.
- Kalemdeki ilanı değiştirme, rezervasyonu başka kaleme taşıma, rezervasyon silme ve rezervasyon tablosunu boşaltma işlemleri denendi. İşlem sonunda dengesiz kalan sipariş reddedildi. Kalem ve rezervasyonların aynı işlemde birlikte düzeltilmesi kabul edildi.
- Sevkiyat başlığındaki satıcı veya depo sonradan değiştirildiğinde mevcut satırlar yeniden denetlendi. Reddedilmiş bir iade talebini tekrar etkinleştirmek miktar tavanını aştığında işlem reddedildi.
- Ayrı bağlantılarla rol değişikliği/alt tür ekleme, sevkiyat/sevkiyat ve iade/iade çakışmaları denendi. Miktar testlerinde `READ COMMITTED` altında kural ihlali, `REPEATABLE READ` altında serileştirme hatası gözlendi. İki bağlantının da sınırı aşarak kaydettiği bir sonuç oluşmadı.

## Teslim geri bildirimi (11 Aralık 2026)

Asistan, SQL for Project tesliminde iki eksik yazdı. İkisi de önce eski sürümde yeniden üretildi, sonra kapatıldı.

| Geri bildirim | Eski sürümde kabul edilen örnek | Yapılan değişiklik |
| --- | --- | --- |
| Farklı siparişlerin toplam rezervasyonu eldeki stoğu aşabiliyor. | 10 adetlik pozisyondan iki siparişe 8 + 8 adet ayrıldı. | Rezervasyon `available_qty` değerini tetikleyiciyle düşüyor. Stok yetmezse mevcut `CHECK(available_qty >= 0)` işlemi reddediyor. İptal edilen siparişin rezervasyonları silinmek zorunda. |
| `orders.total_cents` ile kalem toplamı arasında bütünlük kısıtı yok. | 500 kuruşluk siparişe `total_cents = 1` yazıldı. | İşlem sonunda `total_cents` ile `quantity × unit_price_cents` toplamı karşılaştırılıyor. |

İki kural eşzamanlı bağlantılarla da denendi. Aynı stoğu isteyen iki farklı siparişten ikincisi `READ COMMITTED` altında `23514`, `REPEATABLE READ` altında `40001` aldı. Tablo ve anahtar sayıları değişmedi.

## Kapatılan iş kuralları (13 Aralık 2026)

21 Kasım incelemesinde üç durumun doğrudan SQL ile kabul edildiği not edilmişti. Üçü de kapatıldı, hediye kartı bakiyesi de aynı düzene alındı.

| İş kuralı | Eski sürümde kabul edilen örnek | Yapılan değişiklik |
| --- | --- | --- |
| Para iadesi | 100 kuruş tahsilata karşılık, **reddedilmiş** bir talebe 200 kuruş onaylı geri ödeme yazıldı. | Geri ödeme için talebin onaylanmış olması gerekiyor. Bir ödemenin onaylı geri ödemeleri, tahsil edilen tutarı aşamıyor. |
| Teslim sonrası iade | Durumu `placed` olan sipariş için iade kabul edildi. | İade talebi yalnızca `delivered` durumundaki siparişe açılıyor. |
| Kupon kullanımı | `max_uses = 1` olan kupon iki ayrı siparişte kullanıldı. | Kullanım sayısı limitle, kullanım zamanı promosyon tarihleriyle karşılaştırılıyor. |
| Hediye kartı | Bakiyesinden fazla tutar kullanım olarak yazılabiliyordu. | Kullanım, bakiyeyi tetikleyiciyle düşüyor. Bakiye yetmezse işlem reddediliyor. |

Kupon, hediye kartı ve para iadesi iki ayrı bağlantıyla da denendi. İkinci işlem `READ COMMITTED` altında `23514`, `REPEATABLE READ` altında `40001` aldı. Yeni kurallar tek tek kaldırıldığında testin hata verdiği de görüldü. Tablo, sütun ve anahtar sayıları değişmedi.

Önceki pgAdmin çiziminde `stock_reservations.listing_id` ve müşteri alt türünün `role` sütunu görünmüyordu. Güncel fiziksel şema için teslim SQL’iyle oluşturulan veritabanı esas alınır.

## Testleri yeniden çalıştırma

PostgreSQL istemcisi olan bir makinede, Python 3 ve Psycopg 3 ile aşağıdaki komutları proje kökünde çalıştır. Bağlantı için libpq’nun standart ortam değişkenleri (`PGDATABASE`, `PGHOST`, `PGPORT`, `PGUSER`) veya yerel bağlantı ayarları kullanılır. Bağlantı kullanıcısının test veritabanında şema oluşturma yetkisi olmalıdır.

```sh
python -m pip install "psycopg[binary]>=3,<4"
python tests/verify_postgres.py
```

Test kendine ait benzersiz bir şema açar, SQL dosyasını burada iki kez çalıştırır, örnek kayıtları ekler ve sonunda bu şemayı kaldırır. Olumlu örnekler ile reddedilmesi gereken işlemler otomatik denetlenir. [Doğrulama programı](../tests/verify_postgres.py)


## Diyagram sürümleri

- [Güncel daldaki kavramsal ER diyagramı](MarketLab_ER_Diagram.pdf) on bir sayfada ilişkileri ve gösterimlerini açıklar.
- [Önceki pgAdmin çizimi](er/archive/PG_ER_Diagram.pgerd) son kısıt değişikliklerinden önceki fiziksel şemayı gösterir. Özellikle rezervasyondaki ilan bağlantısı ve alt türlerin rol sütunları karşılaştırılırken bu sürüm farkı dikkate alınmalıdır.
- [Tek sayfalık ER çizimi](er/archive/MarketLab_ER_Diagram-Uygar_Kocakir-Barlas_Sen.pdf) ekip adlarıyla kaydedilmiş önceki PDF kopyasıdır.
